package com.cutagent.editor.model

import org.junit.Assert.*
import org.junit.Test

class VisualToolsTest {
    private val source=Source(id="photo",path="photo",name="photo",mime="image/png",durationUs=SECOND,width=1080,height=1080)
    private fun p()=Project(clips=listOf(Clip(outUs=5*SECOND,background=Background())),
        images=listOf(ImageLayer(sourceId=source.id,endUs=5*SECOND)))
    @Test fun `overlays persist mirror and masks and change without restarting the pipeline`() {
        val original=p()
        for(shape in VisualTools.shapes) for(mirror in VisualTools.mirrors) {
            val changed=original.copy(images=original.images.map {it.copy(effects=Grade(flipX=true,flipY=true,mirror=mirror),mask=Mask(shape=shape,feather=.12f,x=.3f,angle=45f,invert=true))})
            Validator.validate(changed,mapOf(source.id to source))
            assertEquals(changed,decodeProject(projectJson.encodeToString(Project.serializer(),changed)))
            assertEquals(VideoLooks.photoCacheEligible(original.images.single())==VideoLooks.photoCacheEligible(changed.images.single()),PreviewChanges.canReuse(original,changed))
        }
    }
    @Test fun `existing schema twelve overlays migrate unchanged and reject invalid visual settings`() {
        val old=decodeProject("""{"version":12,"images":[{"sourceId":"photo","endUs":1000000}]}""")
        assertEquals(15,old.version);assertEquals(Mask(),old.images.single().mask);assertEquals(Grade(),old.images.single().effects)
        for(layer in listOf(p().images.single().copy(mask=Mask(shape="unknown")),
            p().images.single().copy(mask=Mask(feather=Float.NaN)),p().images.single().copy(effects=Grade(mirror="../")),
            p().images.single().copy(mask=Mask("circle",stroke=60f)),p().images.single().copy(mask=Mask("circle",stroke=6f,strokeColor="red")))) {
            assertTrue(runCatching {Validator.validate(p().copy(images=listOf(layer)),mapOf(source.id to source))}.isFailure)
        }
        val porthole=p().images.single().copy(mask=Mask("circle",size=.4f,x=.8f,y=.3f,invert=true,stroke=7f,strokeColor="#E10600"))
        Validator.validate(p().copy(images=listOf(porthole)),mapOf(source.id to source))
        assertEquals(porthole,decodeProject(projectJson.encodeToString(Project.serializer(),p().copy(images=listOf(porthole)))).images.single())
    }
}
