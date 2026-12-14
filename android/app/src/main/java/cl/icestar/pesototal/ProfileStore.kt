package cl.icestar.pesototal

import org.json.JSONArray
import org.json.JSONObject

/**
 * Perfiles en JSON: asi se guardan y asi se copian de un terminal a otro.
 *
 * El perfil propio siempre esta y siempre va al final: su lectura de respaldo
 * (peso en cualquier parte del codigo) calzaria con etiquetas de clientes.
 */
object ProfileStore {

    fun defaults(): List<LabelProfile> = listOf(LabelProfile.minerva(), LabelProfile.own())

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
        put("largo", p.length)
        put("inicio", p.prefix)
        putSlice("articulo", p.article)
        putSlice("peso", p.weight)
        put("pesoUltimos", p.weightLastDigits)
        put("pesoDecimales", p.weightDecimals)
        putSlice("lote", p.lot)
        put("loteFecha", p.lotDateFormat)
        putSlice("diasVida", p.shelfDays)
        putSlice("vence", p.expiry)
        put("venceFormato", p.expiryFormat)
        put("plantilla", p.template)
        put("omitir", p.omit)
        put("comaDecimal", p.decimalComma)
        put("pantallaPeso", p.weightScreenText)
    }

    private fun JSONObject.putSlice(key: String, s: LabelProfile.Slice?) {
        if (s != null) put(key, JSONObject().put("desde", s.start).put("largo", s.len))
    }

    private fun JSONObject.sliceOf(key: String): LabelProfile.Slice? {
        val o = optJSONObject(key) ?: return null
        return LabelProfile.Slice(o.optInt("desde"), o.optInt("largo"))
    }

    private fun fromJson(o: JSONObject): LabelProfile {
        val id = o.optString("id")
        if (id == LabelProfile.OWN_ID) return LabelProfile.own()
        return LabelProfile(
            id = id.ifBlank { "cliente-" + o.optString("nombre").hashCode() },
            name = o.optString("nombre"),
            chip = o.optString("boton"),
            action = runCatching { LabelProfile.Action.valueOf(o.optString("accion")) }
                .getOrDefault(LabelProfile.Action.ENVIAR),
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
            // ponytail: perfiles guardados con plantillas de fabrica anteriores.
            template = o.optString("plantilla").replace("#21{serie:20}", "")
                .let { if (it == "02{articulo:014}17{vence}10{lote:20}") "#$it" else it },
            omit = o.optString("omitir"),
            decimalComma = o.optBoolean("comaDecimal"),
            weightScreenText = o.optString("pantallaPeso", LabelProfile.SCREEN_DEFAULT)
                .let { if (it == "peso") LabelProfile.SCREEN_DEFAULT else it }
        )
    }
}
