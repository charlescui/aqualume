package com.guimi.photoframe.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BailianPayloadBuilderTest {

    @Test
    fun normalizeBaseUrlHandlesBlankBareHostAndFullEndpointPaths() {
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl(""))
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
        assertEquals("https://ws123.cn-beijing.maas.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("ws123.cn-beijing.maas.aliyuncs.com/api/v1/"))
    }

    @Test
    fun chooseOptimalImageSizeMatchesAspectOrientation() {
        assertEquals("1600x900", BailianPayloadBuilder.chooseOptimalImageSize(3840, 2160))
        assertEquals("1440x1080", BailianPayloadBuilder.chooseOptimalImageSize(4000, 3000))
        assertEquals("1080x1440", BailianPayloadBuilder.chooseOptimalImageSize(3000, 4000))
        assertEquals("900x1600", BailianPayloadBuilder.chooseOptimalImageSize(1080, 1920))
        assertEquals("1280x1280", BailianPayloadBuilder.chooseOptimalImageSize(2000, 2000))
    }

    @Test
    fun buildImageEditRequestMatchesOpenAiCompatibleQwenImageSchema() {
        val req = BailianPayloadBuilder.buildImageEditRequest(
            model = "qwen-image-2.1-turbo",
            prompt = "莫奈油画风格",
            imageDataUri = "data:image/jpeg;base64,AAAA",
            size = "1080x1440"
        )
        assertEquals("qwen-image-2.1-turbo", req.getString("model"))
        assertEquals("data:image/jpeg;base64,AAAA", req.getString("image"))
        assertEquals("1080x1440", req.getString("size"))
        assertEquals(1, req.getInt("n"))
        assertFalse(req.getBoolean("watermark"))
    }

    @Test
    fun buildFirstLastFrameMorphRequestMatchesWan27MediaSchema() {
        val req = BailianPayloadBuilder.buildFirstLastFrameMorphRequest(
            model = "wan2.7-i2v",
            prompt = "现实化画",
            firstFrameDataUri = "data:image/jpeg;base64,FIRST",
            lastFrameDataUri = "data:image/jpeg;base64,LAST",
            durationSec = 5
        )
        assertEquals("wan2.7-i2v", req.getString("model"))
        val media = req.getJSONObject("input").getJSONArray("media")
        assertEquals(2, media.length())
        assertEquals("first_frame", media.getJSONObject(0).getString("type"))
        assertEquals("data:image/jpeg;base64,FIRST", media.getJSONObject(0).getString("url"))
        assertEquals("last_frame", media.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,LAST", media.getJSONObject(1).getString("url"))
        assertEquals(5, req.getJSONObject("parameters").getInt("duration"))
        assertFalse(req.getJSONObject("parameters").getBoolean("watermark"))
    }

    @Test
    fun buildLivingPhotoRequestHandlesWan26FlashAndWan27Schemas() {
        val wan26 = BailianPayloadBuilder.buildLivingPhotoRequest(
            model = "wan2.6-i2v-flash",
            prompt = "微风轻拂",
            imageDataUri = "data:image/jpeg;base64,IMG"
        )
        assertEquals("data:image/jpeg;base64,IMG", wan26.getJSONObject("input").getString("img_url"))
        assertFalse(wan26.getJSONObject("parameters").getBoolean("audio"))

        val wan27 = BailianPayloadBuilder.buildLivingPhotoRequest(
            model = "wan2.7-i2v",
            prompt = "微风轻拂",
            imageDataUri = "data:image/jpeg;base64,IMG"
        )
        assertEquals("first_frame", wan27.getJSONObject("input").getJSONArray("media").getJSONObject(0).getString("type"))
    }

    @Test
    fun responseParsersHandleSuccessAndErrorPayloadsCleanly() {
        val okImg = BailianPayloadBuilder.parseImageEditResponse(
            """{"created":1788339600,"data":[{"url":"https://oss.example/art.png"}]}"""
        )
        assertEquals("https://oss.example/art.png", okImg.imageUrl)
        assertNull(okImg.errorMessage)

        val errImg = BailianPayloadBuilder.parseImageEditResponse(
            """{"error":{"message":"Invalid API-key provided.","code":"InvalidApiKey"}}"""
        )
        assertNull(errImg.imageUrl)
        assertNotNull(errImg.errorMessage)

        val taskOk = BailianPayloadBuilder.parseAsyncTaskResponse(
            """{"output":{"task_id":"t-123","task_status":"SUCCEEDED","video_url":"https://oss.example/v.mp4"}}"""
        )
        assertEquals("SUCCEEDED", taskOk.status)
        assertEquals("https://oss.example/v.mp4", taskOk.videoUrl)

        val (cap, capErr) = BailianPayloadBuilder.parsePoeticCaptionResponse(
            """{"choices":[{"message":{"content":"「海风轻拂的午后时光。」"}}]}"""
        )
        assertEquals("海风轻拂的午后时光", cap)
        assertNull(capErr)
        assertTrue(AigcStyleCatalog.artStyles.size >= 8)
    }
}
