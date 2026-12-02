package com.cutagent.editor.model

/** Fields read by the existing GPU effects can change without resetting decoders/audio. */
object PreviewChanges {
    private fun crossfades(p: Project)=p.clips.map {if(it.transition.preset=="photo_crossfade") it.id to it.transition else null}
    fun canReuse(before: Project,after: Project,sources: Map<String,Source> =emptyMap()): Boolean = pipeline(before)==pipeline(after) && crossfades(before)==crossfades(after) && TitleTracks.signature(before.titles)==TitleTracks.signature(after.titles) &&
        before.images.filter {sources[it.sourceId]?.image!=false}.map {it.id to VideoLooks.photoCacheEligible(it)}==
        after.images.filter {sources[it.sourceId]?.image!=false}.map {it.id to VideoLooks.photoCacheEligible(it)}
    private fun pipeline(p: Project)=p.copy(
        output=p.output.copy(background="#000000",fillMode="solid",blurFill=.6f,blurFillDim=.15f),
        clips=p.clips.map {it.copy(geometry=ClipGeometry(),effects=Grade(),mask=Mask(),keys=emptyList(),
            entrance=Animation(),exit=Animation(),transition=ClipTransition(),background=it.background?.let {Background()},opacity=1f,stretchX=1f,stretchY=1f,maskLocal=false,pointEffects=emptyList(),frame=PhotoFrame())},
        titles=p.titles.map {Title(id=it.id,endUs=SECOND,captionGroupId=it.captionGroupId)},
        images=p.images.map {it.copy(x=.5f,y=.5f,width=.35f,opacity=1f,rotation=0f,crop=SourceCrop(),stretchX=1f,stretchY=1f,effects=Grade(),mask=Mask(),maskCanvas=false,keys=emptyList(),entrance=Animation(),exit=Animation(),frame=PhotoFrame(),pointEffects=emptyList())})
}
