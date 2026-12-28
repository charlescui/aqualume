package com.guimi.photoframe.ai

import org.json.JSONArray
import org.json.JSONObject

data class AigcArtStyle(
    val id: String,
    val name: String,
    val badge: String,
    val subtitle: String,
    val accentHex: String,
    val gradientStart: String,
    val gradientEnd: String,
    val promptTemplate: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("badge", badge)
        put("subtitle", subtitle)
        put("accentHex", accentHex)
        put("gradientStart", gradientStart)
        put("gradientEnd", gradientEnd)
    }
}

data class AigcMotionMood(
    val id: String,
    val name: String,
    val subtitle: String,
    val prompt: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("subtitle", subtitle)
    }
}

/**
 * Curated museum-grade art styles & subtle living-photo motion moods crafted specifically
 * for 32-inch 4K family digital photo frames. Every style faithfully preserves family
 * members' facial features, expressions, and composition while elevating visual artistry.
 */
object AigcStyleCatalog {

    val artStyles: List<AigcArtStyle> = listOf(
        AigcArtStyle(
            id = "aqualume_atelier",
            name = "水漾光影画廊",
            badge = "招牌限定",
            subtitle = "海玻璃清透光影与美术馆微喷质感",
            accentHex = "#85CED1",
            gradientStart = "#1E4B52",
            gradientEnd = "#85CED1",
            promptTemplate = "将这张照片重绘为极具高级感的美术馆收藏级艺术微喷画作。严格保留原图中所有人物的真实面容、神态、姿势与构图。光线采用清澈温润的清晨自然光，暗部融入克制优雅的淡海玻璃水漾蓝（Pantone 14-4812）氛围微光，人物肤色自然通透，背景柔和如高级建筑画廊摄影与细腻水彩过渡，画面干净、克制、富有呼吸感，无任何文字水印。"
        ),
        AigcArtStyle(
            id = "monet_oil",
            name = "莫奈印象派油画",
            badge = "馆藏油画",
            subtitle = "斑驳阳光与厚涂画布笔触，挂客厅极美",
            accentHex = "#E2B778",
            gradientStart = "#3A4E48",
            gradientEnd = "#D8B37A",
            promptTemplate = "将这张照片转绘为法国印象派大师莫奈风格的油画作品。忠实保留原图人物的五官神态与场景布局，运用丰富温润的厚涂油画笔触、斑驳跳跃的午后阳光与柔和的补色光影层次，呈现巴黎奥赛美术馆馆藏级别的亚麻画布肌理与暖意，整体高雅温暖，无任何文字签名。"
        ),
        AigcArtStyle(
            id = "ghibli_summer",
            name = "宫崎骏夏日手绘",
            badge = "治愈动画",
            subtitle = "通透晴空与手绘水彩背景，温暖电影感",
            accentHex = "#78C2D4",
            gradientStart = "#2D5F7C",
            gradientEnd = "#9ED9C5",
            promptTemplate = "将这张照片重绘为经典吉卜力/宫崎骏手绘动画电影风格插画。自然保留原图人物的辨识度、发型、衣着与温馨神情，使用清澈治愈的手绘线条、柔和明亮的夏日阳光、蓬松云朵与水彩质感的自然背景，色彩通透温暖，宛如动画电影中珍藏的一帧，无字幕无水印。"
        ),
        AigcArtStyle(
            id = "watercolor_botanical",
            name = "法式淡彩水彩",
            badge = "棉纸绘本",
            subtitle = "轻盈水晕与高雅留白，温润棉纸纹理",
            accentHex = "#92C2AE",
            gradientStart = "#44645C",
            gradientEnd = "#C4DFD3",
            promptTemplate = "将这张照片创作为法式高端艺术绘本风格的透明水彩画。忠实保留人物特征与温馨构图，画面呈现细腻的水色晕染、柔和边线与温润手工冷压棉纸纹理，色调淡雅清透带有高级呼吸留白，像装裱在客厅墙上的原作水彩画，无文字水印。"
        ),
        AigcArtStyle(
            id = "ink_poetry",
            name = "新中式青绿水墨",
            badge = "东方雅韵",
            subtitle = "淡青设色与宣纸意境，清雅客厅格调",
            accentHex = "#6BA5A3",
            gradientStart = "#1F3738",
            gradientEnd = "#87B6AF",
            promptTemplate = "将这张照片演绎为当代新中式青绿设色工笔水墨画。完整保留人物的面貌神韵与构图主体，融合宋画淡雅设色、细腻墨韵与温润宣纸纤维质感，点缀清浅石青与浅绛暖色，留白雅致高级，兼具现代极简审美与东方诗意，无印章无题字。"
        ),
        AigcArtStyle(
            id = "clay_miniature",
            name = "手作黏土童话",
            badge = "全家趣味",
            subtitle = "精致软陶微缩模型与柔和移轴景深",
            accentHex = "#E59A82",
            gradientStart = "#5E3C39",
            gradientEnd = "#E8B098",
            promptTemplate = "将这张照片重新演绎为精致的手工定格动画软陶黏土微缩世界。可爱且高度神似地保留人物的发型、穿搭、表情与动作细节，所有人物与场景呈现细腻哑光手作黏土、织物与微缩模型质感，配合温暖柔和的电影棚拍柔光与浅景深移轴效果，童趣高级又充满爱意，无文字。"
        ),
        AigcArtStyle(
            id = "cinematic_film",
            name = "港风复古胶片",
            badge = "电影定格",
            subtitle = "柯达中画幅胶片颗粒，琥珀暖调光影",
            accentHex = "#D29263",
            gradientStart = "#2A2421",
            gradientEnd = "#C88A58",
            promptTemplate = "将这张照片升华为高级中画幅 120 柯达复古电影胶片剧照。完全保留真实人物样貌与自然表情，强化细腻柔和的胶片颗粒、温润琥珀高光与青灰暗部层次，呈现电影大师般的浅景深光学质感与故事氛围，干净克制，无黑边无字幕。"
        ),
        AigcArtStyle(
            id = "art_magazine",
            name = "极简艺术画报",
            badge = "画廊大片",
            subtitle = "建筑级光影构图，高端生活美学杂志感",
            accentHex = "#A5B7BE",
            gradientStart = "#232B30",
            gradientEnd = "#8FA6AF",
            promptTemplate = "将这张照片重塑为高端生活美学与建筑设计杂志（Kinfolk / Cereal 风格）封面级摄影艺术作品。忠实保留人物真实样貌与姿态，优化空间光线为极简通透的北向美术馆自然漫射光，统一色彩为低饱和高级莫兰迪暖灰与清透水蓝调，细节锐利精致、氛围宁静优雅，无任何排版文字。"
        )
    )

    val motionMoods: List<AigcMotionMood> = listOf(
        AigcMotionMood(
            id = "gentle_breeze",
            name = "微风轻拂",
            subtitle = "发丝、衣角、云水轻柔微动，像会呼吸的画",
            prompt = "极其自然细腻的慢动作生活微动画面：人物保持温暖自然的微表情与轻柔呼吸，发丝与衣物随微风轻轻拂动，背景中的光斑、水面、树叶或云朵缓慢轻盈地流动。镜头几乎静止如高端艺术画框，画面极度稳定清晰、无畸变、无剧烈运动，充满宁静治愈的客厅画廊美感。"
        ),
        AigcMotionMood(
            id = "golden_sunlight",
            name = "光影流转",
            subtitle = "暖阳缓缓掠过画面，微尘光斑轻柔闪烁",
            prompt = "温暖治愈的电影级自然光影流动画框效果：柔和的金色午后阳光缓缓在画面与人物轮廓间轻柔移动，空气中细微的光晕与水面反光轻轻闪烁，人物神态安然自然地微微眨眼或浅笑。镜头沉稳优雅，保持原图高水准构图与真实细节，宁静高级。"
        ),
        AigcMotionMood(
            id = "cinematic_push",
            name = "电影缓推",
            subtitle = "极慢呼吸推镜配合自然微动，大片沉浸感",
            prompt = "大师级电影慢速呼吸推镜效果：镜头极其平滑缓慢地向前微微推进，主体人物眼神自然灵动、带有一丝温柔笑意，背景环境光影与微风细节真实流动。画质通透锐利，运动克制流畅，绝不夸张变形，宛如美术馆 4K 动态影像装置。"
        )
    )

    const val REALITY_TO_ART_MORPH_PROMPT =
        "一段极其丝滑优雅的艺术变幻动态画框：画面从首帧真实细腻的生活照片开始，柔和的光影如水波般轻轻漫过画面，色彩与笔触逐渐苏醒、晕染，最终自然流畅地蜕变为尾帧的艺术画作。主体人物与构图全程稳定对齐，过渡如梦似幻、克制高级，适合客厅 4K 艺术画框静谧循环播放。"

    const val DUAL_PHOTO_MORPH_PROMPT =
        "一段温暖流畅的时光流转电影短片：镜头从首帧记忆画面出发，在柔和自然的光影流转与轻微镜头呼吸感中，平滑、自然、富有诗意地过渡衔接至尾帧画面。画面清晰稳定、色彩和谐温暖，毫无突兀跳切，呈现珍贵的家庭时光纪念感。"

    fun findArtStyle(id: String?): AigcArtStyle =
        artStyles.firstOrNull { it.id == id } ?: artStyles.first()

    fun findMotionMood(id: String?): AigcMotionMood =
        motionMoods.firstOrNull { it.id == id } ?: motionMoods.first()

    fun pickRotatingDailyStyle(dayIndex: Int): AigcArtStyle {
        val curatedDaily = listOf(
            "aqualume_atelier",
            "monet_oil",
            "ghibli_summer",
            "watercolor_botanical",
            "ink_poetry",
            "cinematic_film"
        )
        val pickedId = curatedDaily[Math.floorMod(dayIndex, curatedDaily.size)]
        return findArtStyle(pickedId)
    }

    fun buildArtPrompt(style: AigcArtStyle, customWish: String?): String {
        val wish = customWish?.trim().orEmpty()
        return if (wish.isBlank()) {
            style.promptTemplate
        } else {
            "${style.promptTemplate} 用户的特别创意要求：$wish（同时保持画面和谐高级与主体自然）。"
        }
    }

    fun toCatalogJson(): JSONObject = JSONObject().apply {
        put("styles", JSONArray().apply { artStyles.forEach { put(it.toJson()) } })
        put("motionMoods", JSONArray().apply { motionMoods.forEach { put(it.toJson()) } })
    }
}
