package com.cutagent.editor.data

import android.content.Context
import androidx.room.*
import androidx.room.withTransaction
import com.cutagent.editor.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString

@Entity(tableName="projects") data class ProjectRow(@PrimaryKey val id: String, val name: String,
    val modified: Long, val archived: Boolean=false, val revision: Long=0, val cursor: Int=0, val json: String)
@Entity(tableName="versions",primaryKeys=["projectId","position"])
data class VersionRow(val projectId: String,val position: Int,val json: String)
@Entity(tableName="sources") data class SourceRow(@PrimaryKey val id: String,val json: String)
@Entity(tableName="jobs") data class JobRow(@PrimaryKey val id: String,val projectId: String,val revision: Long,
    val snapshot: String,val status: String,val message: String="",val uri: String="")
@Dao interface StoreDao {
    @Query("SELECT * FROM projects ORDER BY modified DESC") fun projects(): Flow<List<ProjectRow>>
    @Query("SELECT * FROM projects WHERE id=:id") suspend fun project(id: String): ProjectRow?
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun project(row: ProjectRow)
    @Query("DELETE FROM projects WHERE id=:id") suspend fun deleteProject(id: String)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun version(row: VersionRow)
    @Query("SELECT * FROM versions WHERE projectId=:id AND position=:position") suspend fun version(id: String,position: Int): VersionRow?
    @Query("DELETE FROM versions WHERE projectId=:id AND position>:position") suspend fun dropRedo(id: String,position: Int)
    @Query("DELETE FROM versions WHERE projectId=:id") suspend fun deleteVersions(id: String)
    @Query("SELECT * FROM sources") suspend fun sources(): List<SourceRow>
    @Query("SELECT json FROM versions") suspend fun allVersionJson(): List<String>
    @Query("DELETE FROM sources WHERE id IN (:ids)") suspend fun deleteSources(ids: List<String>)
    @Insert suspend fun source(row: SourceRow)
    @Update suspend fun updateSource(row: SourceRow)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun job(row: JobRow)
    @Query("SELECT * FROM jobs WHERE id=:id") suspend fun job(id: String): JobRow?
    @Query("SELECT * FROM jobs ORDER BY rowid DESC LIMIT 20") fun jobs(): Flow<List<JobRow>>
    @Query("UPDATE jobs SET status='failed', message='Android stopped the export. Open the project and export again.' WHERE status IN ('queued','running')") suspend fun recoverJobs()
}
@Database(entities=[ProjectRow::class,VersionRow::class,SourceRow::class,JobRow::class],version=1,exportSchema=false)
abstract class EditorDb: RoomDatabase() { abstract fun dao(): StoreDao }

class Store private constructor(context: Context) {
    val db=Room.databaseBuilder(context.applicationContext,EditorDb::class.java,"cutagent.db").build()
    val dao=db.dao()
    suspend fun sources(): Map<String,Source> = withContext(Dispatchers.IO) {
        dao.sources().map {row ->
            val source=projectJson.decodeFromString<Source>(row.json)
            if(source.metadataVersion>=2) source else {
                // Metadata only; no frame extraction. Upgrade pre-0.2 imports once.
                val upgraded=runCatching {Importer.probeOrientation(source)}.getOrDefault(source)
                if(upgraded!=source) dao.updateSource(SourceRow(source.id,projectJson.encodeToString(upgraded)))
                upgraded
            }
        }.associateBy {it.id}
    }
    suspend fun create(name: String): ProjectRow = db.withTransaction {
        val row=ProjectRow(newId(),name.ifBlank { "Untitled edit" },System.currentTimeMillis(),json=projectJson.encodeToString(Project()))
        dao.project(row); dao.version(VersionRow(row.id,0,row.json)); row
    }
    suspend fun commit(id: String,expected: Long,p: Project): ProjectRow = db.withTransaction {
        val old=requireNotNull(dao.project(id)); require(old.revision==expected) { "Project changed. Reopen it before editing." }
        Validator.validate(p,sources())
        val json=projectJson.encodeToString(p)
        if(json==old.json) return@withTransaction old
        dao.dropRedo(id,old.cursor)
        val row=old.copy(json=json,revision=old.revision+1,cursor=old.cursor+1,modified=System.currentTimeMillis())
        dao.version(VersionRow(id,row.cursor,json)); dao.project(row); row
    }
    suspend fun history(id: String,expected: Long,step: Int): ProjectRow = db.withTransaction {
        val old=requireNotNull(dao.project(id)); require(old.revision==expected)
        val v=dao.version(id,old.cursor+step) ?: return@withTransaction old
        old.copy(json=v.json,cursor=v.position,revision=old.revision+1,modified=System.currentTimeMillis()).also { dao.project(it) }
    }
    suspend fun delete(id: String) = db.withTransaction { dao.deleteVersions(id); dao.deleteProject(id) }
    suspend fun pruneUnusedSources(context: Context) {
        val unused=db.withTransaction {
            val retained=dao.allVersionJson().map {decodeProject(it)}
                .flatMap {p -> p.clips.filter {it.background==null}.map {it.sourceId}+p.music.map {it.sourceId}+p.images.map {it.sourceId}}.toSet()
            val orphaned=sources().values.filter {it.id !in retained}
            if(orphaned.isNotEmpty()) dao.deleteSources(orphaned.map {it.id})
            orphaned
        }
        withContext(Dispatchers.IO) {
            val root=java.io.File(context.filesDir,"sources").canonicalFile
            unused.forEach { source ->
                val file=java.io.File(source.path).canonicalFile
                if(file.parentFile==root) file.delete()
            }
        }
    }
    companion object {
        @Volatile private var instance: Store?=null
        fun get(context: Context): Store=instance ?: synchronized(this) { instance ?: Store(context).also { instance=it } }
    }
}
