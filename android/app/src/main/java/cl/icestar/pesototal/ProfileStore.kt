package cl.icestar.pesototal

import org.json.JSONArray
import org.json.JSONObject

/**
 * Perfiles en JSON: asi se guardan y asi se copian de un terminal a otro.
 * El perfil SUMA (etiqueta propia) siempre esta y siempre va al final.
 */
object ProfileStore {

    fun defaults(): List<LabelProfile> =
        listOf(LabelProfile.minerva(), LabelProfile.carnicos(), LabelProfile.own())

    fun decode(json: String): List<LabelProfile> {
        if (json.isBlank()) return defaults()
        val array = JSONArray(json)
        val list = (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
        return withOwnLast(list)
    }

    /** Para Ajustes: un JSON roto no puede dejar la burbuja sin perfiles. */
    fun decodeOrDefaults(json: String): List<LabelProfile> =
        runCatching { decode(json) }.getOrElse { defaults() }

    fun encode(profiles: List<LabelProfile>): String =
        JSONArray().apply { withOwnLast(profiles).forEach { put(toJson(it)) } }.toString(2)

    fun withOwnLast(list: List<LabelProfile>): List<LabelProfile> {
        val own = list.firstOrNull { it.isOwn } ?: LabelProfile.own()
        return list.filterNot { it.isOwn } + own
    }

    /** Id nuevo legible y unico: "cliente-3". */
    fun newId(existing: List<LabelProfile>): String {
        var n = existing.size + 1
        while (existing.any { it.id == "cliente-$n" }) n++
        return "cliente-$n"
    }

    private fun toJson(p: LabelProfile) = JSONObject().apply {
        put("id", p.id)
        put("nombre", p.name)
        put("boton", p.chip)
        put("accion", p.action.name)
        put("formatos", JSONArray().apply { p.formats.forEach { put(formatJson(it)) } })
        put("plantilla", p.template)
        put("omitir", p.omit)
        put("comaDecimal", p.decimalComma)
        put("pantallaPeso", p.weightScreenText)
        put("variantes", JSONArray().apply { p.variants.forEach { put(variantJson(it)) } })
        put("variante", p.variant)
    }

    private fun formatJson(f: LabelFormat) = JSONObject().apply {
        put("nombre", f.name)
        put("tipo", f.kind.name)
        put("largo", f.length)
        put("inicio", f.prefix)
        putSlice("articulo", f.article)
        putSlice("peso", f.weight)
        put("pesoUltimos", f.weightLastDigits)
        put("pesoDecimales", f.weightDecimals)
        putSlice("lote", f.lot)
        put("loteFecha", f.lotDateFormat)
        putSlice("diasVida", f.shelfDays)
        putSlice("vence", f.expiry)
        put("venceFormato", f.expiryFormat)
        put("gs1Articulo", f.gs1ArticleLen)
        put("gs1Lote", f.gs1LotLen)
    }

    private fun variantJson(v: LabelProfile.Variant) = JSONObject().apply {
        put("nombre", v.name)
        putAffix("articulo", v.article)
        putAffix("lote", v.lot)
        putAffix("vence", v.expiry)
        putAffix("peso", v.weight)
    }

    private fun JSONObject.putSlice(key: String, s: LabelProfile.Slice?) {
        if (s != null) put(key, JSONObject().put("desde", s.start).put("largo", s.len))
    }

    private fun JSONObject.sliceOf(key: String): LabelProfile.Slice? {
        val o = optJSONObject(key) ?: return null
        return LabelProfile.Slice(o.optInt("desde"), o.optInt("largo"))
    }

    private fun JSONObject.putAffix(key: String, a: LabelProfile.Affix) {
        if (a.prefix.isNotEmpty() || a.suffix.isNotEmpty()) {
            put(key, JSONObject().put("prefijo", a.prefix).put("sufijo", a.suffix))
        }
    }

    private fun JSONObject.affixOf(key: String): LabelProfile.Affix {
        val o = optJSONObject(key) ?: return LabelProfile.Affix()
        return LabelProfile.Affix(o.optString("prefijo"), o.optString("sufijo"))
    }

    private fun fromJson(o: JSONObject): LabelProfile {
        val id = o.optString("id")
        if (id == LabelProfile.OWN_ID) return LabelProfile.own()
        // Perfiles de antes: un solo tipo de etiqueta, en el mismo objeto.
        val formats = o.optJSONArray("formatos")
            ?.let { a -> (0 until a.length()).map { formatOf(a.getJSONObject(it)) } }
            ?: listOf(formatOf(o))
        val variants = o.optJSONArray("variantes")
            ?.let { a -> (0 until a.length()).map { variantOf(a.getJSONObject(it)) } }
            .orEmpty()
        return LabelProfile(
            id = id.ifBlank { "cliente-" + o.optString("nombre").hashCode() },
            name = o.optString("nombre"),
            chip = o.optString("boton"),
            action = runCatching { LabelProfile.Action.valueOf(o.optString("accion")) }
                .getOrDefault(LabelProfile.Action.ENVIAR),
            formats = formats,
            // ponytail: perfiles guardados con plantillas de fabrica anteriores.
            template = o.optString("plantilla").replace("#21{serie:20}", "")
                .let { if (it == "02{articulo:014}17{vence}10{lote:20}") "#$it" else it },
            omit = o.optString("omitir"),
            decimalComma = o.optBoolean("comaDecimal"),
            weightScreenText = o.optString("pantallaPeso", LabelProfile.SCREEN_DEFAULT)
                .let { if (it == "peso") LabelProfile.SCREEN_DEFAULT else it },
            variants = variants,
            variant = o.optInt("variante", -1).takeIf { it in variants.indices } ?: -1
        )
    }

    private fun formatOf(o: JSONObject) = LabelFormat(
        // En un perfil de antes "nombre" es el del perfil, no el del tipo.
        name = if (o.has("tipo")) o.optString("nombre") else "",
        kind = runCatching { LabelFormat.Kind.valueOf(o.optString("tipo")) }
            .getOrDefault(LabelFormat.Kind.POSICIONES),
        length = o.optInt("largo"),
        prefix = o.optString("inicio"),
        article = o.sliceOf("articulo"),
        weight = o.sliceOf("peso"),
        weightLastDigits = o.optInt("pesoUltimos"),
        weightDecimals = o.optInt("pesoDecimales", 2),
        lot = o.sliceOf("lote"),
        lotDateFormat = o.optString("loteFecha"),
        shelfDays = o.sliceOf("diasVida"),
        expiry = o.sliceOf("vence"),
        expiryFormat = o.optString("venceFormato", "yyMMdd"),
        gs1ArticleLen = o.optInt("gs1Articulo", 7),
        gs1LotLen = o.optInt("gs1Lote", 10)
    )

    private fun variantOf(o: JSONObject) = LabelProfile.Variant(
        name = o.optString("nombre"),
        article = o.affixOf("articulo"),
        lot = o.affixOf("lote"),
        expiry = o.affixOf("vence"),
        weight = o.affixOf("peso")
    )
}
