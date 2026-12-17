package cl.icestar.pesototal

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Perfil de un cliente: que tipos de etiqueta reconoce, que se hace con ellas
 * y como se arma lo que recibe el WMS. Sin Android: se prueba en la JVM.
 */
data class LabelProfile(
    val id: String,
    val name: String,
    /** Texto corto del boton de modo de la burbuja en vez de SUMA. "" = del nombre. */
    val chip: String = "",
    val action: Action = Action.ENVIAR,
    /** Tipos de etiqueta del cliente; manda el primero que calce. */
    val formats: List<LabelFormat> = listOf(LabelFormat()),
    /** Codigo que recibe el WMS: {articulo:014} {vence} {lote:20} {peso} {codigo}. */
    val template: String = "",
    /** Posiciones de la etiqueta que {codigo} no pasa al WMS: "1-4, 20". */
    val omit: String = "",
    /** El WMS recibe el peso con coma decimal en vez de punto. */
    val decimalComma: Boolean = false,
    /** Texto que aparece en la pantalla del WMS donde se pide el peso. */
    val weightScreenText: String = SCREEN_DEFAULT,
    /** Juegos de prefijos y sufijos; el operario los alterna desde la burbuja. */
    val variants: List<Variant> = emptyList(),
    /** Variante en uso. -1 = ninguna: los datos van tal cual. */
    val variant: Int = -1
) {
    enum class Action { SUMAR, ENVIAR }

    /** Posiciones 1-based, como EXTRAE de Excel y como se cuentan a mano. */
    data class Slice(val start: Int, val len: Int)

    data class Affix(val prefix: String = "", val suffix: String = "") {
        /** Un dato vacio sigue vacio: no se inventa un lote "AC". */
        fun wrap(value: String) = if (value.isEmpty()) value else prefix + value + suffix
    }

    data class Variant(
        val name: String,
        val article: Affix = Affix(),
        val lot: Affix = Affix(),
        val expiry: Affix = Affix(),
        val weight: Affix = Affix()
    )

    val isOwn: Boolean get() = id == OWN_ID

    val activeVariant: Variant? get() = variants.getOrNull(variant)

    companion object {
        /** El perfil de siempre: etiqueta propia 92 + peso, que suma. */
        const val OWN_ID = "propia"

        /** Lo que dice Easy WMS en la pantalla donde pide el peso. */
        const val SCREEN_DEFAULT = "Introduzca peso"

        fun own() = LabelProfile(id = OWN_ID, name = "SUMA", action = Action.SUMAR)

        /** Red Carnica / Minerva, segun la especificacion de 51 digitos. */
        fun minerva() = LabelProfile(
            id = "minerva51",
            name = "Red Cárnica / Minerva 51",
            chip = "MIN51",
            action = Action.ENVIAR,
            formats = listOf(
                LabelFormat(
                    name = "51 dígitos",
                    length = 51,
                    prefix = "3000",
                    article = Slice(19, 9),
                    weight = Slice(28, 7),
                    weightLastDigits = 5,
                    weightDecimals = 2,
                    lot = Slice(35, 8),
                    lotDateFormat = "ddMMyyyy",
                    shelfDays = Slice(43, 3)
                )
            ),
            template = "#02{articulo:014}17{vence}10{lote:20}"
        )

        /** Alimentos Carnicos: GS1 (92)(310n)(10)(17), en cualquier orden. */
        fun carnicos() = LabelProfile(
            id = "carnicos",
            name = "Cárnicos",
            chip = "CARN",
            action = Action.ENVIAR,
            formats = listOf(LabelFormat(name = "GS1 (92)", kind = LabelFormat.Kind.GS1, prefix = "92")),
            template = "#02{articulo:014}10{lote:20}17{vence}",
            weightScreenText = "Introduzca cantidad",
            variants = listOf(Variant("Lote con AC", lot = Affix(prefix = "AC")))
        )
    }
}

/** Un tipo de etiqueta de un cliente: como se reconoce y donde esta cada dato. */
data class LabelFormat(
    val name: String = "",
    val kind: Kind = Kind.POSICIONES,
    /** Largo exacto del codigo. 0 = cualquier largo. */
    val length: Int = 0,
    /** El codigo empieza con este texto. "" = cualquiera. */
    val prefix: String = "",
    val article: LabelProfile.Slice? = null,
    val weight: LabelProfile.Slice? = null,
    /** Del tramo del peso se toman solo los ultimos N digitos. 0 = todo el tramo. */
    val weightLastDigits: Int = 0,
    val weightDecimals: Int = 2,
    val lot: LabelProfile.Slice? = null,
    /** El lote es una fecha con este formato (ddMMyyyy): vence = lote + dias de vida. */
    val lotDateFormat: String = "",
    val shelfDays: LabelProfile.Slice? = null,
    /** Vencimiento escrito tal cual en la etiqueta. Manda sobre lote + dias. */
    val expiry: LabelProfile.Slice? = null,
    val expiryFormat: String = "yyMMdd",
    /** GS1 sin separador (FNC1): cuantos caracteres trae el (92) y el (10). */
    val gs1ArticleLen: Int = 7,
    val gs1LotLen: Int = 10
) {
    enum class Kind { POSICIONES, GS1 }
}

/** Reconoce una etiqueta con un perfil y saca sus datos. */
object ProfileEngine {

    /** Separador GS1 (FNC1) tal como lo entrega el lector. */
    const val GS = '\u001D'

    data class Parsed(
        val profile: LabelProfile,
        val format: LabelFormat,
        /** La etiqueta sin separadores ni parentesis. */
        val code: String,
        val article: String,
        val lot: String,
        /** AAMMDD, o "" si la etiqueta no trae vencimiento. */
        val expiry: String,
        val kg: Double?,
        /** Decimales con que se escribe el peso: los del tipo, o los del AI 310n. */
        val decimals: Int,
        /** Codigo transformado para el WMS. "" si el perfil no tiene plantilla. */
        val output: String
    ) {
        /** Misma clave que [Label.Chain]: las sumas se consolidan igual. */
        val chain: String
            get() = listOf(Label.normalizeArticle(article), lot.trim(), expiry)
                .joinToString(Label.SEP)

        /** El peso tal como se escribe en el WMS: 27.38 o 27,38. */
        val weightText: String?
            get() = kg?.let { formatWeight(it, decimals, profile.decimalComma) }
    }

    sealed class Outcome {
        object NoMatch : Outcome()
        data class Ok(val parsed: Parsed) : Outcome()
        /** Calzo el largo y el inicio, pero la etiqueta no se pudo leer. */
        data class Bad(val profile: LabelProfile, val reason: String) : Outcome()
    }

    class ProfileError(message: String) : Exception(message)

    // "(92)1000282(3103)..." escrito a mano: los parentesis hacen de separador.
    private val HRI = Regex("""\((\d{2,4})\)""")

    /** La etiqueta como se cuenta a mano: sin separador GS1 ni parentesis. */
    fun plainOf(code: String): String = HRI.replace(code) { it.groupValues[1] }.filter { it != GS }

    fun matches(f: LabelFormat, plain: String): Boolean =
        (f.length > 0 || f.prefix.isNotEmpty()) &&
            (f.length == 0 || plain.length == f.length) &&
            plain.startsWith(f.prefix)

    /** El perfil propio no se resuelve aqui: lo lee [WeightParser]. */
    fun formatFor(p: LabelProfile, code: String): LabelFormat? {
        if (p.isOwn) return null
        val plain = plainOf(code)
        return p.formats.firstOrNull { matches(it, plain) }
    }

    /** La burbuja trabaja con un solo perfil: lo que no calza se rechaza. */
    fun identify(p: LabelProfile, code: String): Outcome {
        val f = formatFor(p, code) ?: return Outcome.NoMatch
        return try {
            Outcome.Ok(parse(p, f, code))
        } catch (e: ProfileError) {
            Outcome.Bad(p, e.message.orEmpty())
        }
    }

    fun parse(p: LabelProfile, f: LabelFormat, code: String): Parsed {
        val parsed = when (f.kind) {
            LabelFormat.Kind.POSICIONES -> byPosition(p, f, plainOf(code))
            LabelFormat.Kind.GS1 -> byGs1(p, f, code)
        }
        val output = if (p.template.isBlank()) "" else render(p.template, parsed)
        return parsed.copy(output = output)
    }

    private fun byPosition(p: LabelProfile, f: LabelFormat, code: String): Parsed {
        val article = slice(code, f.article, "artículo")
        val lot = slice(code, f.lot, "lote")
        val kg = f.weight?.let { weightOf(slice(code, it, "peso"), f) }
        val expiry = expiryOf(code, f, lot)
        return Parsed(p, f, code, article, lot, expiry, kg, f.weightDecimals, "")
    }

    private fun byGs1(p: LabelProfile, f: LabelFormat, code: String): Parsed {
        val ai = gs1Fields(code, f)
        val article = ai["92"] ?: ai["02"] ?: ai["01"] ?: ""
        val expiry = ai["17"]?.let { reformat(it, "yyMMdd", "vencimiento") }.orEmpty()
        val weightAi = ai.keys.firstOrNull { it.length == 4 && it.startsWith("310") }
        val decimals = weightAi?.let { it[3] - '0' } ?: 2
        val kg = weightAi?.let { gs1Weight(ai.getValue(it), decimals) }
        return Parsed(p, f, plainOf(code), article, ai["10"].orEmpty(), expiry, kg, decimals, "")
    }

    /** AI de largo fijo: cuantos caracteres trae el dato. */
    private val FIXED = mapOf(
        "00" to 18, "01" to 14, "02" to 14,
        "11" to 6, "12" to 6, "13" to 6, "15" to 6, "16" to 6, "17" to 6
    )
    private val VARIABLE = setOf("21", "22", "30", "37", "90", "91", "93", "94", "95", "96", "97", "98", "99")

    /**
     * Separa los AI de una etiqueta GS1. Con separador, (92) y (10) terminan en
     * el; sin el, se usan los largos del tipo de etiqueta.
     * ponytail: otros AI variables sin separador se leen hasta el final.
     */
    fun gs1Fields(raw: String, f: LabelFormat): Map<String, String> {
        val code = HRI.replace(raw) { "$GS${it.groupValues[1]}" }
        val hasGs = GS in code
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < code.length) {
            if (code[i] == GS) {
                i++
                continue
            }
            if (i + 2 > code.length) throw ProfileError("GS1: sobra \"${code.substring(i)}\" al final")
            val two = code.substring(i, i + 2)
            val ai: String
            val len: Int?
            when {
                two in FIXED -> {
                    ai = two
                    len = FIXED.getValue(two)
                }
                two[0] == '3' && two[1] in '1'..'6' -> {
                    if (i + 4 > code.length) throw ProfileError("GS1: ($two) viene incompleto")
                    ai = code.substring(i, i + 4)
                    len = 6
                }
                two == "92" -> {
                    ai = two
                    len = if (hasGs) null else f.gs1ArticleLen
                }
                two == "10" -> {
                    ai = two
                    len = if (hasGs) null else f.gs1LotLen
                }
                two in VARIABLE -> {
                    ai = two
                    len = null
                }
                else -> throw ProfileError("GS1: el identificador ($two) de la posición ${i + 1} no se conoce")
            }
            val start = i + ai.length
            val untilGs = code.indexOf(GS, start).let { if (it < 0) code.length else it }
            val end = if (len == null) untilGs else minOf(start + len, untilGs)
            val value = code.substring(start, end)
            // "(3102)9,690" escrito a mano trae coma y es mas corto: se acepta.
            if (len != null && value.length != len && value.none { it == ',' || it == '.' }) {
                throw ProfileError("GS1: ($ai) viene incompleto")
            }
            out[ai] = value
            i = end
        }
        return out
    }

    private fun gs1Weight(value: String, decimals: Int): Double {
        if (value.any { it == ',' || it == '.' }) {
            return value.replace(',', '.').toDoubleOrNull()
                ?: throw ProfileError("El peso no es un número: $value")
        }
        val n = value.toLongOrNull() ?: throw ProfileError("El peso no es un número: $value")
        return n / Math.pow(10.0, decimals.toDouble())
    }

    private fun slice(code: String, s: LabelProfile.Slice?, field: String): String {
        if (s == null) return ""
        val from = s.start - 1
        val to = from + s.len
        if (s.start < 1 || s.len < 1 || to > code.length) {
            throw ProfileError("La posición de $field queda fuera de la etiqueta")
        }
        return code.substring(from, to)
    }

    private fun weightOf(block: String, f: LabelFormat): Double {
        val digits = if (f.weightLastDigits > 0) block.takeLast(f.weightLastDigits) else block
        val n = digits.toLongOrNull() ?: throw ProfileError("El peso no es un número: $digits")
        return n / Math.pow(10.0, f.weightDecimals.toDouble())
    }

    private fun expiryOf(code: String, f: LabelFormat, lot: String): String {
        f.expiry?.let { return reformat(slice(code, it, "vencimiento"), f.expiryFormat, "vencimiento") }
        if (f.shelfDays == null || f.lotDateFormat.isBlank() || lot.isEmpty()) return ""
        val days = slice(code, f.shelfDays, "días de vida").toLongOrNull()
            ?: throw ProfileError("Los días de vida no son un número")
        return dateOf(lot, f.lotDateFormat, "lote").plusDays(days).format(YYMMDD)
    }

    private fun reformat(raw: String, pattern: String, field: String): String =
        dateOf(raw, pattern, field).format(YYMMDD)

    private fun dateOf(raw: String, pattern: String, field: String): LocalDate = try {
        LocalDate.parse(raw, DateTimeFormatter.ofPattern(pattern, Locale.ROOT))
    } catch (e: Exception) {
        throw ProfileError("La fecha de $field ($raw) no calza con $pattern")
    }

    // {nombre} o {nombre:20} (rellena con espacios) o {nombre:014} (con ceros).
    private val PLACEHOLDER = Regex("""\{(\w+)(?::(0?)(\d+))?\}""")

    /** Arma lo que recibe el WMS; la variante en uso pone sus prefijos y sufijos. */
    fun render(template: String, parsed: Parsed): String {
        val v = parsed.profile.activeVariant
        return PLACEHOLDER.replace(template) { m ->
            val name = m.groupValues[1]
            val value = when (name) {
                "articulo" -> v?.article?.wrap(parsed.article) ?: parsed.article
                "lote" -> v?.lot?.wrap(parsed.lot) ?: parsed.lot
                "vence" -> v?.expiry?.wrap(parsed.expiry) ?: parsed.expiry
                "peso" -> parsed.weightText.orEmpty().let { v?.weight?.wrap(it) ?: it }
                "codigo" -> omitChars(parsed.code, parsed.profile.omit)
                else -> throw ProfileError("La plantilla usa {$name}, que no existe")
            }
            val width = m.groupValues[3].toIntOrNull() ?: return@replace value
            if (value.length > width) {
                throw ProfileError("$name tiene ${value.length} caracteres y la plantilla pide $width")
            }
            value.padStart(width, if (m.groupValues[2] == "0") '0' else ' ')
        }
    }

    /** "1-4, 20" quita los caracteres 1 a 4 y el 20, contando desde 1. */
    fun omitChars(code: String, spec: String): String {
        val drop = HashSet<Int>()
        for (part in spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            val ends = part.split('-').map { it.trim().toIntOrNull() }
            val from = ends.first()
            val to = ends.last()
            if (ends.size > 2 || from == null || to == null || from < 1 || to < from) {
                throw ProfileError("Omitir: \"$part\" no es una posición ni un rango (ej. 1-4, 20)")
            }
            if (to > code.length) {
                throw ProfileError("Omitir: la posición $to queda fuera de la etiqueta (${code.length} caracteres)")
            }
            drop += from..to
        }
        return code.filterIndexed { i, _ -> (i + 1) !in drop }
    }

    fun formatWeight(kg: Double, decimals: Int, comma: Boolean): String {
        val s = String.format(Locale.US, "%.${decimals}f", kg)
        return if (comma) s.replace('.', ',') else s
    }

    /** Lo que falta para que el perfil sirva. Vacio = se puede guardar. */
    fun problems(p: LabelProfile): List<String> {
        if (p.isOwn) return emptyList()
        val out = mutableListOf<String>()
        if (p.name.isBlank()) out += "Falta el nombre"
        if (p.formats.isEmpty()) out += "Agrega al menos un tipo de etiqueta"
        p.formats.forEachIndexed { i, f ->
            val tag = f.name.ifBlank { "Tipo ${i + 1}" }
            if (f.length == 0 && f.prefix.isEmpty()) {
                out += "$tag: pon el largo o el inicio, sin eso calzaría con cualquier código"
            }
            if (p.action == LabelProfile.Action.SUMAR && f.kind == LabelFormat.Kind.POSICIONES && f.weight == null) {
                out += "$tag: para sumar falta la posición del peso"
            }
        }
        if (p.action == LabelProfile.Action.ENVIAR && p.template.isBlank()) {
            out += "Para enviar al WMS falta la plantilla"
        }
        if (p.omit.isNotBlank() && "{codigo" !in p.template) {
            out += "Omitir caracteres solo aplica si la plantilla usa {codigo}"
        }
        if (p.variants.any { it.name.isBlank() }) out += "Cada variante necesita un nombre"
        return out
    }

    private val YYMMDD = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT)
}
