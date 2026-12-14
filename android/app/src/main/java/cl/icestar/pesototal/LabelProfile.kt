package cl.icestar.pesototal

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Perfil de etiqueta de un cliente: como se reconoce, donde esta cada dato y
 * que se hace con ella. Sin Android: se prueba en la JVM.
 *
 * Las posiciones son 1-based, como EXTRAE de Excel y como se cuentan a mano
 * sobre la etiqueta.
 */
data class LabelProfile(
    val id: String,
    val name: String,
    /** Texto corto del boton de modo de la burbuja en vez de SUMA. "" = del nombre. */
    val chip: String = "",
    val action: Action = Action.ENVIAR,
    /** Largo exacto del codigo. 0 = cualquier largo. */
    val length: Int = 0,
    /** El codigo empieza con este texto. "" = cualquiera. */
    val prefix: String = "",
    val article: Slice? = null,
    val weight: Slice? = null,
    /** Del tramo del peso se toman solo los ultimos N digitos. 0 = todo el tramo. */
    val weightLastDigits: Int = 0,
    val weightDecimals: Int = 2,
    val lot: Slice? = null,
    /** El lote es una fecha con este formato (ddMMyyyy): vence = lote + dias de vida. */
    val lotDateFormat: String = "",
    val shelfDays: Slice? = null,
    /** Vencimiento escrito tal cual en la etiqueta. Manda sobre lote + dias. */
    val expiry: Slice? = null,
    val expiryFormat: String = "yyMMdd",
    /** Codigo que recibe el WMS: {articulo:014} {vence} {lote:20} {peso} {codigo}. */
    val template: String = "",
    /** Posiciones de la etiqueta que {codigo} no pasa al WMS: "1-4, 20". */
    val omit: String = "",
    /** El WMS recibe el peso con coma decimal en vez de punto. */
    val decimalComma: Boolean = false,
    /** Texto que aparece en la pantalla del WMS donde se pide el peso. */
    val weightScreenText: String = SCREEN_DEFAULT
) {
    enum class Action { SUMAR, ENVIAR }

    data class Slice(val start: Int, val len: Int)

    val isOwn: Boolean get() = id == OWN_ID

    companion object {
        /** El perfil de siempre: etiqueta propia 92 + peso, que suma. */
        const val OWN_ID = "propia"

        /** Lo que dice Easy WMS en la pantalla donde pide el peso. */
        const val SCREEN_DEFAULT = "Introduzca peso"

        fun own() = LabelProfile(
            id = OWN_ID,
            name = "Suma de pesos (etiqueta propia 92)",
            action = Action.SUMAR
        )

        /** Red Carnica / Minerva, segun la especificacion de 51 digitos. */
        fun minerva() = LabelProfile(
            id = "minerva51",
            name = "Red Cárnica / Minerva 51",
            chip = "MIN51",
            action = Action.ENVIAR,
            length = 51,
            prefix = "3000",
            article = Slice(19, 9),
            weight = Slice(28, 7),
            weightLastDigits = 5,
            weightDecimals = 2,
            lot = Slice(35, 8),
            lotDateFormat = "ddMMyyyy",
            shelfDays = Slice(43, 3),
            template = "#02{articulo:014}17{vence}10{lote:20}"
        )
    }
}

/** Reconoce una etiqueta entre los perfiles y saca sus datos. */
object ProfileEngine {

    data class Parsed(
        val profile: LabelProfile,
        val code: String,
        val article: String,
        val lot: String,
        /** AAMMDD, o "" si la etiqueta no trae vencimiento. */
        val expiry: String,
        val kg: Double?,
        /** Codigo transformado para el WMS. "" si el perfil no tiene plantilla. */
        val output: String
    ) {
        /** Misma clave que [Label.Chain]: las sumas se consolidan igual. */
        val chain: String
            get() = listOf(Label.normalizeArticle(article), lot.trim(), expiry)
                .joinToString(Label.SEP)

        /** El peso tal como se escribe en el WMS: 27.38 o 27,38. */
        val weightText: String?
            get() = kg?.let { formatWeight(it, profile) }
    }

    sealed class Outcome {
        object NoMatch : Outcome()
        data class Ok(val parsed: Parsed) : Outcome()
        /** Calzo el largo y el prefijo, pero la etiqueta no se pudo leer. */
        data class Bad(val profile: LabelProfile, val reason: String) : Outcome()
    }

    class ProfileError(message: String) : Exception(message)

    /** El perfil propio no se resuelve aqui: lo lee [WeightParser]. */
    fun matches(p: LabelProfile, code: String): Boolean =
        !p.isOwn &&
            (p.length > 0 || p.prefix.isNotEmpty()) &&
            (p.length == 0 || code.length == p.length) &&
            code.startsWith(p.prefix)

    /** La burbuja trabaja con un solo perfil: lo que no calza se rechaza. */
    fun identify(p: LabelProfile, code: String): Outcome {
        if (!matches(p, code)) return Outcome.NoMatch
        return try {
            Outcome.Ok(parse(p, code))
        } catch (e: ProfileError) {
            Outcome.Bad(p, e.message.orEmpty())
        }
    }

    fun parse(p: LabelProfile, code: String): Parsed {
        val article = slice(code, p.article, "artículo")
        val lot = slice(code, p.lot, "lote")
        val kg = p.weight?.let { weightOf(slice(code, it, "peso"), p) }
        val expiry = expiryOf(code, p, lot)
        val parsed = Parsed(p, code, article, lot, expiry, kg, "")
        val output = if (p.template.isBlank()) "" else render(p.template, parsed)
        return parsed.copy(output = output)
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

    private fun weightOf(block: String, p: LabelProfile): Double {
        val digits = if (p.weightLastDigits > 0) block.takeLast(p.weightLastDigits) else block
        val n = digits.toLongOrNull() ?: throw ProfileError("El peso no es un número: $digits")
        return n / Math.pow(10.0, p.weightDecimals.toDouble())
    }

    private fun expiryOf(code: String, p: LabelProfile, lot: String): String {
        p.expiry?.let { return reformat(slice(code, it, "vencimiento"), p.expiryFormat, "vencimiento") }
        if (p.shelfDays == null || p.lotDateFormat.isBlank() || lot.isEmpty()) return ""
        val days = slice(code, p.shelfDays, "días de vida").toLongOrNull()
            ?: throw ProfileError("Los días de vida no son un número")
        return dateOf(lot, p.lotDateFormat, "lote").plusDays(days).format(YYMMDD)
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

    fun render(template: String, parsed: Parsed): String =
        PLACEHOLDER.replace(template) { m ->
            val name = m.groupValues[1]
            val value = when (name) {
                "articulo" -> parsed.article
                "lote" -> parsed.lot
                "vence" -> parsed.expiry
                "peso" -> parsed.weightText.orEmpty()
                "codigo" -> omitChars(parsed.code, parsed.profile.omit)
                else -> throw ProfileError("La plantilla usa {$name}, que no existe")
            }
            val width = m.groupValues[3].toIntOrNull() ?: return@replace value
            if (value.length > width) {
                throw ProfileError("$name tiene ${value.length} caracteres y la plantilla pide $width")
            }
            value.padStart(width, if (m.groupValues[2] == "0") '0' else ' ')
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

    fun formatWeight(kg: Double, p: LabelProfile): String {
        val s = String.format(Locale.US, "%.${p.weightDecimals}f", kg)
        return if (p.decimalComma) s.replace('.', ',') else s
    }

    /** Lo que falta para que el perfil sirva. Vacio = se puede guardar. */
    fun problems(p: LabelProfile): List<String> {
        if (p.isOwn) return emptyList()
        val out = mutableListOf<String>()
        if (p.name.isBlank()) out += "Falta el nombre"
        if (p.length == 0 && p.prefix.isEmpty()) {
            out += "Pon el largo o el inicio: sin eso calzaría con cualquier código"
        }
        if (p.action == LabelProfile.Action.ENVIAR && p.template.isBlank()) {
            out += "Para enviar al WMS falta la plantilla"
        }
        if (p.omit.isNotBlank() && "{codigo" !in p.template) {
            out += "Omitir caracteres solo aplica si la plantilla usa {codigo}"
        }
        if (p.action == LabelProfile.Action.SUMAR && p.weight == null) {
            out += "Para sumar falta la posición del peso"
        }
        return out
    }

    private val YYMMDD = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT)
}
