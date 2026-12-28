package com.guimi.photoframe.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BailianPayloadBuilderTest {

    @Test
    fun normalizeBaseUrlHandlesBlankWorkspaceIdBareHostAndFullEndpointPaths() {
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl(""))
        assertEquals("https://llm-abc123.cn-beijing.maas.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("llm-abc123"))
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertEquals("https://dashscope.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions"))
        assertEquals("https://ws123.cn-beijing.maas.aliyuncs.com", BailianPayloadBuilder.normalizeBaseUrl("ws123.cn-beijing.maas.aliyuncs.com/api/v1/"))
    }

    @Test
    fun chooseOptimalImageSizeOutputsCrisp2KMatchingOrientation() {
        assertEquals("1920x1080", BailianPayloadBuilder.chooseOptimalImageSize(3840, 2160))
        assertEquals("1920x1440", BailianPayloadBuilder.chooseOptimalImageSize(4000, 3000))
        assertEquals("1440x1920", BailianPayloadBuilder.chooseOptimalImageSize(3000, 4000))
        assertEquals("1080x1920", BailianPayloadBuilder.chooseOptimalImageSize(1080, 1920))
        assertEquals("1536x1536", BailianPayloadBuilder.chooseOptimalImageSize(2000, 2000))
    }

    @Test
    fun buildImageEditRequestDefaultsToQwenImage3ProWithThinkingAndNegativePrompt() {
        val req = BailianPayloadBuilder.buildImageEditRequest(
            model = BailianPayloadBuilder.DEFAULT_IMAGE_MODEL,
            prompt = "莫奈油画风格",
            imageDataUri = "data:image/jpeg;base64,AAAA",
            size = "1440x1920"
        )
        assertEquals("qwen-image-3.0-pro", req.getString("model"))
        assertEquals("data:image/jpeg;base64,AAAA", req.getString("image"))
        assertEquals("1440x1920", req.getString("size"))
        assertEquals(1, req.getInt("n"))
        assertTrue(req.getBoolean("enable_thinking"))
        assertTrue(req.getString("negative_prompt").isNotBlank())
        assertFalse(req.getBoolean("watermark"))
    }

    @Test
    fun buildFirstLastFrameMorphRequestMatchesWan3PrimeAndHappyWanPrimeSchemas() {
        val wan3 = BailianPayloadBuilder.buildFirstLastFrameMorphRequest(
            model = "wan3.0-video-prime",
            prompt = "现实化画",
            firstFrameDataUri = "data:image/jpeg;base64,FIRST",
            lastFrameDataUri = "data:image/jpeg;base64,LAST",
            durationSec = 5
        )
        assertEquals("wan3.0-video-prime", wan3.getString("model"))
        val media = wan3.getJSONObject("input").getJSONArray("media")
        assertEquals(2, media.length())
        assertEquals("first_frame", media.getJSONObject(0).getString("type"))
        assertEquals("last_frame", media.getJSONObject(1).getString("type"))
        assertEquals("1080P", wan3.getJSONObject("parameters").getString("resolution"))
        assertEquals("adaptive", wan3.getJSONObject("parameters").getString("ratio"))
        assertFalse(wan3.getJSONObject("parameters").getBoolean("audio"))
        assertFalse(wan3.getJSONObject("parameters").getBoolean("watermark"))

        val happy = BailianPayloadBuilder.buildFirstLastFrameMorphRequest(
            model = "happywan-prime",
            prompt = "现实化画",
            firstFrameDataUri = "data:image/jpeg;base64,FIRST",
            lastFrameDataUri = "data:image/jpeg;base64,LAST",
            durationSec = 5
        )
        assertEquals("happywan-prime", happy.getString("model"))
        assertEquals("auto", happy.getJSONObject("parameters").getString("reference_task_type"))
        assertEquals("1080P", happy.getJSONObject("parameters").getString("resolution"))
    }

    @Test
    fun buildLivingPhotoRequestSupportsWan3PrimeHappyWanPrimeAndLegacyModels() {
        val wan3 = BailianPayloadBuilder.buildLivingPhotoRequest(
            model = "wan3.0-video-prime",
            prompt = "微风轻拂",
            imageDataUri = "data:image/jpeg;base64,IMG"
        )
        assertEquals("wan3.0-video-prime", wan3.getString("model"))
        assertEquals("first_frame", wan3.getJSONObject("input").getJSONArray("media").getJSONObject(0).getString("type"))
        assertEquals("1080P", wan3.getJSONObject("parameters").getString("resolution"))
        assertEquals("adaptive", wan3.getJSONObject("parameters").getString("ratio"))

        val happy = BailianPayloadBuilder.buildLivingPhotoRequest(
            model = "happywan-prime",
            prompt = "微风轻拂",
            imageDataUri = "data:image/jpeg;base64,IMG"
        )
        assertEquals("auto", happy.getJSONObject("parameters").getString("reference_task_type"))
    }

    @Test
    fun buildPoeticCaptionRequestDefaultsToQwen4Max() {
        val req = BailianPayloadBuilder.buildPoeticCaptionRequest(
            model = BailianPayloadBuilder.DEFAULT_VISION_MODEL,
            imageDataUri = "data:image/jpeg;base64,IMG"
        )
        assertEquals("qwen4-max", req.getString("model"))
        assertFalse(req.getBoolean("enable_thinking"))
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
