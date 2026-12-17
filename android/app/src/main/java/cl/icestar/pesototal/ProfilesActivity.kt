package cl.icestar.pesototal

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/*
 * Pantallas de perfiles de etiquetas. Las vistas se arman en codigo: son
 * formularios simples y asi no hacen falta tres layouts mas.
 */

private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
private const val EXTRA_ID = "perfil"

private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

private fun Context.page(): Pair<ScrollView, LinearLayout> {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(32))
    }
    val scroll = ScrollView(this).apply {
        setBackgroundColor(getColor(R.color.white))
        addView(column)
    }
    return scroll to column
}

private fun Context.label(value: String, size: Float, color: Int, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

private fun Context.section(value: String) =
    label(value, 12f, R.color.corp_muted, bold = true).apply {
        letterSpacing = 0.08f
        setPadding(0, dp(22), 0, dp(2))
    }

/** Titulo de un campo y, debajo, para que sirve. */
private fun Context.title(col: LinearLayout, name: String, help: String) {
    col.addView(label(name, 14f, R.color.corp_navy, bold = true).apply { setPadding(0, dp(12), 0, 0) })
    if (help.isNotEmpty()) col.addView(label(help, 12f, R.color.corp_muted))
}

private fun Context.button(value: String, primary: Boolean, onClick: () -> Unit) =
    Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 14f
        setBackgroundResource(if (primary) R.drawable.bg_button_primary else R.drawable.bg_button_light)
        setTextColor(getColor(if (primary) R.color.white else R.color.corp_navy))
        layoutParams = LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }

private fun Context.input(hint: String, value: String, numeric: Boolean = false, mono: Boolean = false) =
    EditText(this).apply {
        this.hint = hint
        setText(value)
        textSize = 14f
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setBackgroundResource(R.drawable.bg_field_light)
        setTextColor(getColor(R.color.corp_body))
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        if (mono) typeface = Typeface.MONOSPACE
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) }
    }

/** Dos campos lado a lado: desde/largo, prefijo/sufijo. */
private fun Context.pair(col: LinearLayout, left: EditText, right: EditText) {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    row.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
    row.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f))
    col.addView(row)
}

private fun Context.cardBox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setBackgroundResource(R.drawable.bg_card_light)
    setPadding(dp(12), dp(4), dp(12), dp(12))
    layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) }
}

private fun EditText.int(default: Int = 0) = text.toString().trim().toIntOrNull() ?: default

private fun EditText.str() = text.toString().trim()

private fun num(v: Int) = if (v == 0) "" else v.toString()

private fun Context.toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

/** Lista de perfiles: editar, agregar, copiar a otro terminal. */
class ProfilesActivity : AppCompatActivity() {

    private lateinit var s: Settings
    private lateinit var list: LinearLayout

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        s = PesoApp.instance.settings
        val (scroll, col) = page()
        col.addView(label("Perfiles de etiquetas", 22f, R.color.corp_navy, bold = true))
        col.addView(
            label(
                "La burbuja trabaja con un solo perfil a la vez. El operario lo cambia en la burbuja, " +
                    "con el botón «⚙ Perfil». Toca un perfil de cliente para editarlo.",
                13f, R.color.corp_muted
            ).apply { setPadding(0, dp(6), 0, dp(6)) }
        )
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list)
        col.addView(button("Agregar perfil", primary = true) { edit(null) })
        col.addView(section("COPIAR A OTROS TERMINALES"))
        col.addView(button("Compartir perfiles", primary = false) { share() })
        col.addView(button("Pegar perfiles copiados", primary = false) { paste() })
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        list.removeAllViews()
        val active = s.activeProfile.id
        s.profiles.forEach { list.addView(row(it, it.id == active)) }
    }

    private fun row(p: LabelProfile, active: Boolean): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_light)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
        }
        row.addView(label((if (active) "● " else "") + p.name, 16f, R.color.corp_navy, bold = true))
        row.addView(label(describe(p, active), 12f, R.color.corp_muted))
        if (!p.isOwn) row.setOnClickListener { edit(p.id) }
        return row
    }

    private fun describe(p: LabelProfile, active: Boolean): String {
        val parts = mutableListOf<String>()
        if (active) parts += "En uso"
        if (p.isOwn) {
            parts += "Suma el peso de la etiqueta 92 (lo de siempre)"
        } else {
            parts += if (p.action == LabelProfile.Action.ENVIAR) "Envía al WMS" else "Suma el peso"
            parts += if (p.formats.size == 1) "1 tipo de etiqueta" else "${p.formats.size} tipos de etiqueta"
            if (p.variants.isNotEmpty()) parts += "${p.variants.size} variante(s)"
        }
        return parts.joinToString(" · ")
    }

    private fun edit(profileId: String?) {
        startActivity(Intent(this, ProfileEditActivity::class.java).putExtra(EXTRA_ID, profileId))
    }

    private fun share() {
        val json = ProfileStore.encode(s.profiles)
        InsertAccessibilityService.copy(this, json)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, json)
        startActivity(Intent.createChooser(send, "Compartir perfiles"))
    }

    /** Reemplaza todos los perfiles por los copiados, previa confirmacion. */
    private fun paste() {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val copied = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        val incoming = copied?.takeIf { it.isNotBlank() }
            ?.let { runCatching { ProfileStore.decode(it) }.getOrNull() }
        if (incoming == null) {
            toast("No hay perfiles copiados. Copia el texto que te compartieron y vuelve a intentar.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Pegar perfiles")
            .setMessage(
                "Se reemplazan los ${s.profiles.size} perfiles de este terminal por los " +
                    "${incoming.size} copiados:\n\n" + incoming.joinToString("\n") { "· " + it.name }
            )
            .setPositiveButton("Reemplazar") { _, _ ->
                s.profiles = incoming
                render()
            }
            .setNegativeButton(R.string.cancelar, null)
            .show()
    }
}

/** Formulario de un perfil, con prueba sobre una etiqueta real. */
class ProfileEditActivity : AppCompatActivity() {

    private lateinit var s: Settings
    private lateinit var profileId: String
    private var existing: LabelProfile? = null
    private var activeVariant = -1

    private lateinit var name: EditText
    private lateinit var chip: EditText
    private lateinit var sum: RadioButton
    private lateinit var formatsBox: LinearLayout
    private val formatForms = mutableListOf<FormatForm>()
    private lateinit var comma: CheckBox
    private lateinit var omit: EditText
    private lateinit var template: EditText
    private lateinit var screenText: EditText
    private lateinit var variantsBox: LinearLayout
    private val variantForms = mutableListOf<VariantForm>()
    private lateinit var test: EditText
    private lateinit var result: TextView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        s = PesoApp.instance.settings
        val all = s.profiles
        val wanted = intent.getStringExtra(EXTRA_ID)
        existing = all.firstOrNull { it.id == wanted && !it.isOwn }
        val p = existing ?: LabelProfile(id = ProfileStore.newId(all), name = "")
        profileId = p.id
        activeVariant = p.variant

        val (scroll, col) = page()
        col.addView(label(if (existing == null) "Nuevo perfil" else p.name, 22f, R.color.corp_navy, bold = true))

        col.addView(section("PERFIL"))
        title(col, "Nombre", "Cómo aparece en la burbuja y en sus avisos.")
        name = input("Ej. Cárnicos", p.name).also { col.addView(it) }

        title(
            col, "Texto del botón de la burbuja",
            "Lo que dice el botón de modo de la burbuja cuando este perfil está en uso, en vez de SUMA. " +
                "Hasta 8 caracteres. Vacío = las primeras letras del nombre."
        )
        chip = input("Ej. CARN", p.chip, mono = true).apply {
            filters = arrayOf(InputFilter.LengthFilter(8), InputFilter.AllCaps())
        }.also { col.addView(it) }

        title(
            col, "Qué hace con la etiqueta",
            "Enviar al WMS: arma un código nuevo con la plantilla, lo escribe en el WMS y luego escribe el peso. " +
                "Sumar: lee el peso y lo acumula en la burbuja, como la etiqueta propia."
        )
        val send = RadioButton(this).apply {
            text = "Enviar al WMS (transformar el código)"
            id = View.generateViewId()
        }
        sum = RadioButton(this).apply {
            text = "Sumar el peso en la burbuja"
            id = View.generateViewId()
        }
        val group = RadioGroup(this)
        group.addView(send)
        group.addView(sum)
        group.check(if (p.action == LabelProfile.Action.SUMAR) sum.id else send.id)
        col.addView(group)

        col.addView(section("TIPOS DE ETIQUETA"))
        col.addView(
            label(
                "Un cliente puede traer etiquetas distintas. Cada escaneo se compara con los tipos de arriba " +
                    "hacia abajo; manda el primero que calce por largo e inicio.",
                12f, R.color.corp_muted
            )
        )
        formatsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(formatsBox)
        p.formats.forEach { addFormat(it) }
        col.addView(button("Agregar tipo de etiqueta", primary = false) { addFormat(LabelFormat()) })

        col.addView(section("LO QUE RECIBE EL WMS"))
        title(
            col, "Plantilla",
            "Texto exacto que se escribe en el WMS. Lo que está fuera de llaves se copia tal cual " +
                "(ej. #02, 10 y 17 son identificadores GS1). Datos: {articulo} {lote} {vence} {peso} {codigo}. " +
                "{articulo:014} rellena con ceros a la izquierda hasta 14; {lote:20} rellena con espacios hasta 20. " +
                "{vence} sale como AAMMDD. {codigo} es la etiqueta original completa, menos lo que se omita abajo."
        )
        template = input("Ej. #02{articulo:014}10{lote:20}17{vence}", p.template, mono = true)
            .also { col.addView(it) }
        title(
            col, "Omitir caracteres de la etiqueta",
            "Posiciones de la etiqueta original que NO pasan al WMS en {codigo}. Separa con comas; " +
                "usa guion para un rango. Ej.: 1-4, 20 quita los 4 primeros y el carácter 20."
        )
        omit = input("Ej. 1-4, 20", p.omit, mono = true).also { col.addView(it) }
        comma = CheckBox(this).apply {
            text = "El WMS recibe el peso con coma (27,38) en vez de punto (27.38)"
            isChecked = p.decimalComma
        }.also { col.addView(it) }
        title(
            col, "Texto de la pantalla del peso",
            "Palabras que aparecen en la pantalla del WMS donde se pide el peso. La app espera a verlas " +
                "para escribir el peso. Vacío = escribe el peso apenas cambia el campo."
        )
        screenText = input("Ej. Introduzca peso", p.weightScreenText).also { col.addView(it) }

        col.addView(section("VARIANTES: PREFIJOS Y SUFIJOS"))
        col.addView(
            label(
                "Juegos de prefijos y sufijos que se agregan a los datos antes de armar la plantilla. " +
                    "No son perfiles nuevos: el operario los alterna en la burbuja con el botón «Variante». " +
                    "Ej.: «Lote con AC» pone AC delante del lote.",
                12f, R.color.corp_muted
            )
        )
        variantsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(variantsBox)
        p.variants.forEach { addVariant(it) }
        col.addView(button("Agregar variante", primary = false) { addVariant(LabelProfile.Variant("")) })

        col.addView(section("PROBAR CON UNA ETIQUETA"))
        col.addView(
            label(
                "Escanea o pega una etiqueta real para ver qué se leería y qué recibiría el WMS. No envía nada. " +
                    "También sirve el texto bajo el código de barras, con paréntesis: (92)1000282(3103)019500…",
                12f, R.color.corp_muted
            )
        )
        test = input("Etiqueta", "", mono = true).also { col.addView(it) }
        col.addView(button("Probar", primary = false) { runTest() })
        result = label("", 13f, R.color.corp_body).apply {
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, 0)
            setTextIsSelectable(true)
        }.also { col.addView(it) }

        col.addView(button("Guardar", primary = true) { save() })
        if (existing != null) col.addView(button("Eliminar perfil", primary = false) { delete() })
        setContentView(scroll)
    }

    // ------------------------------------------------------ tipos de etiqueta

    private inner class FormatForm(f: LabelFormat) {
        val card = cardBox()
        private val formatName: EditText
        private val gs1: RadioButton
        private val length: EditText
        private val prefix: EditText
        private val slices = LinkedHashMap<String, Pair<EditText, EditText>>()
        private val weightLast: EditText
        private val weightDecimals: EditText
        private val lotFormat: EditText
        private val expiryFormat: EditText
        private val gs1Article: EditText
        private val gs1Lot: EditText

        init {
            val ctx = this@ProfileEditActivity
            title(card, "Nombre del tipo", "Solo para reconocerlo aquí. Ej.: caja, canastilla, GS1.")
            formatName = input("Ej. Caja", f.name).also { card.addView(it) }

            title(card, "Cómo se leen los datos", "")
            val byPos = RadioButton(ctx).apply {
                text = "Por posiciones (desde / largo)"
                id = View.generateViewId()
            }
            gs1 = RadioButton(ctx).apply {
                text = "GS1 estándar: (92) artículo, (310n) peso, (10) lote, (17) vence, en cualquier orden"
                id = View.generateViewId()
            }
            val kind = RadioGroup(ctx)
            kind.addView(byPos)
            kind.addView(gs1)
            card.addView(kind)

            title(
                card, "Largo exacto",
                "Cuántos caracteres tiene la etiqueta. Si se escanea una de otro largo, este tipo no calza. " +
                    "Vacío = no se revisa (en GS1 el largo cambia, déjalo vacío)."
            )
            length = input("Ej. 51", num(f.length), numeric = true).also { card.addView(it) }
            title(
                card, "Empieza con",
                "Caracteres fijos con que empiezan siempre estas etiquetas. Ej.: 3000, o 92 en GS1. Vacío = no se revisa."
            )
            prefix = input("Ej. 92", f.prefix, mono = true).also { card.addView(it) }

            // Por posiciones
            val pos = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            pos.addView(
                label(
                    "Desde = número del primer carácter del dato (el primero de la etiqueta es 1). " +
                        "Largo = cuántos caracteres ocupa. Deja vacío lo que la etiqueta no trae.",
                    12f, R.color.corp_muted
                ).apply { setPadding(0, dp(12), 0, 0) }
            )
            sliceRow(pos, "articulo", "Artículo", "Código del producto. Va en {articulo} y agrupa la suma.", f.article)
            sliceRow(pos, "peso", "Peso", "Tramo donde viene el peso, sin coma ni punto.", f.weight)
            sliceRow(pos, "lote", "Lote", "Va en {lote}. Si es una fecha, sirve para calcular el vencimiento.", f.lot)
            sliceRow(
                pos, "diasVida", "Días de vida útil",
                "Días que dura el producto desde la fecha del lote. Con esto se calcula el vencimiento.", f.shelfDays
            )
            sliceRow(
                pos, "vence", "Vencimiento escrito",
                "Solo si la etiqueta trae la fecha de vencimiento. Si está, manda sobre lote + días.", f.expiry
            )
            title(
                pos, "Tomar solo los últimos dígitos del peso",
                "Si el tramo del peso trae ceros o relleno adelante, toma solo los últimos N. " +
                    "Ej.: tramo 0102738 con 5 = 02738. Vacío = todo el tramo."
            )
            weightLast = input("Ej. 5", num(f.weightLastDigits), numeric = true).also { pos.addView(it) }
            title(pos, "Decimales del peso", "Cuántos de esos dígitos son decimales. 02738 con 2 = 27,38 kg.")
            weightDecimals = input("Ej. 2", f.weightDecimals.toString(), numeric = true).also { pos.addView(it) }
            title(
                pos, "Formato de la fecha del lote",
                "Solo si el lote es una fecha. dd = día, MM = mes, yyyy = año con 4 dígitos, yy = con 2. " +
                    "Ej.: 04112026 es ddMMyyyy. Vacío = el lote no es fecha."
            )
            lotFormat = input("Ej. ddMMyyyy", f.lotDateFormat, mono = true).also { pos.addView(it) }
            title(pos, "Formato del vencimiento escrito", "Cómo viene escrita la fecha de vencimiento. Ej.: 270103 es yyMMdd.")
            expiryFormat = input("Ej. yyMMdd", f.expiryFormat, mono = true).also { pos.addView(it) }
            card.addView(pos)

            // GS1
            val std = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            std.addView(
                label(
                    "Los datos se buscan por su identificador. El peso usa los decimales que indica el (310n): " +
                        "3103 = 3 decimales. El vencimiento sale del (17).",
                    12f, R.color.corp_muted
                ).apply { setPadding(0, dp(12), 0, 0) }
            )
            title(
                std, "Largo del artículo (92) y del lote (10)",
                "Solo se usan si el lector no manda el separador GS1. Ej.: artículo 1000282 = 7; lote 262235661R = 10."
            )
            gs1Article = input("Artículo", f.gs1ArticleLen.toString(), numeric = true)
            gs1Lot = input("Lote", f.gs1LotLen.toString(), numeric = true)
            pair(std, gs1Article, gs1Lot)
            card.addView(std)

            fun show(isGs1: Boolean) {
                pos.visibility = if (isGs1) View.GONE else View.VISIBLE
                std.visibility = if (isGs1) View.VISIBLE else View.GONE
            }
            kind.check(if (f.kind == LabelFormat.Kind.GS1) gs1.id else byPos.id)
            show(f.kind == LabelFormat.Kind.GS1)
            kind.setOnCheckedChangeListener { _, checked -> show(checked == gs1.id) }

            val form = this
            card.addView(button("Quitar este tipo", primary = false) {
                formatsBox.removeView(card)
                formatForms.remove(form)
            })
        }

        private fun sliceRow(col: LinearLayout, key: String, fieldName: String, help: String, current: LabelProfile.Slice?) {
            title(col, fieldName, help)
            val from = input("Desde", current?.start?.toString().orEmpty(), numeric = true)
            val len = input("Largo", current?.len?.toString().orEmpty(), numeric = true)
            pair(col, from, len)
            slices[key] = from to len
        }

        private fun slice(key: String): LabelProfile.Slice? {
            val (from, len) = slices.getValue(key)
            val start = from.int()
            val size = len.int()
            return if (start > 0 && size > 0) LabelProfile.Slice(start, size) else null
        }

        fun read() = LabelFormat(
            name = formatName.str(),
            kind = if (gs1.isChecked) LabelFormat.Kind.GS1 else LabelFormat.Kind.POSICIONES,
            length = length.int(),
            prefix = prefix.str(),
            article = slice("articulo"),
            weight = slice("peso"),
            weightLastDigits = weightLast.int(),
            weightDecimals = weightDecimals.int(2),
            lot = slice("lote"),
            lotDateFormat = lotFormat.str(),
            shelfDays = slice("diasVida"),
            expiry = slice("vence"),
            expiryFormat = expiryFormat.str().ifEmpty { "yyMMdd" },
            gs1ArticleLen = gs1Article.int(7),
            gs1LotLen = gs1Lot.int(10)
        )
    }

    private fun addFormat(f: LabelFormat) {
        val form = FormatForm(f)
        formatForms += form
        formatsBox.addView(form.card)
    }

    // -------------------------------------------------------------- variantes

    private inner class VariantForm(v: LabelProfile.Variant) {
        val card = cardBox()
        private val variantName: EditText
        private val affixes = LinkedHashMap<String, Pair<EditText, EditText>>()

        init {
            title(card, "Nombre de la variante", "Lo que se ve en la burbuja al elegirla.")
            variantName = input("Ej. Lote con AC", v.name).also { card.addView(it) }
            affixRow("articulo", "Artículo", v.article)
            affixRow("lote", "Lote", v.lot)
            affixRow("vence", "Vencimiento", v.expiry)
            affixRow("peso", "Peso", v.weight)
            val form = this
            card.addView(button("Quitar esta variante", primary = false) {
                variantsBox.removeView(card)
                variantForms.remove(form)
            })
        }

        private fun affixRow(key: String, fieldName: String, a: LabelProfile.Affix) {
            title(card, fieldName, "")
            val pre = input("Prefijo", a.prefix, mono = true)
            val suf = input("Sufijo", a.suffix, mono = true)
            pair(card, pre, suf)
            affixes[key] = pre to suf
        }

        private fun affix(key: String): LabelProfile.Affix {
            val (pre, suf) = affixes.getValue(key)
            // Sin trim: un espacio puede ser parte del prefijo.
            return LabelProfile.Affix(pre.text.toString(), suf.text.toString())
        }

        fun read() = LabelProfile.Variant(
            name = variantName.str(),
            article = affix("articulo"),
            lot = affix("lote"),
            expiry = affix("vence"),
            weight = affix("peso")
        )
    }

    private fun addVariant(v: LabelProfile.Variant) {
        val form = VariantForm(v)
        variantForms += form
        variantsBox.addView(form.card)
    }

    // ------------------------------------------------------------------- todo

    private fun read(): LabelProfile {
        val variants = variantForms.map { it.read() }
        return LabelProfile(
            id = profileId,
            name = name.str(),
            chip = chip.str(),
            action = if (sum.isChecked) LabelProfile.Action.SUMAR else LabelProfile.Action.ENVIAR,
            formats = formatForms.map { it.read() },
            template = template.str(),
            omit = omit.str(),
            decimalComma = comma.isChecked,
            weightScreenText = screenText.str(),
            variants = variants,
            variant = activeVariant.takeIf { it in variants.indices } ?: -1
        )
    }

    private fun runTest() {
        val p = read()
        val code = test.text.toString().trim()
        if (code.isEmpty()) {
            result.text = "Escanea o pega una etiqueta primero."
            return
        }
        val f = ProfileEngine.formatFor(p, code)
        if (f == null) {
            val plain = ProfileEngine.plainOf(code)
            val why = mutableListOf("No calza con ningún tipo de etiqueta.", "Largo leído: ${plain.length}")
            p.formats.forEachIndexed { i, t ->
                val tag = t.name.ifBlank { "Tipo ${i + 1}" }
                why += "$tag pide" + (if (t.length > 0) " largo ${t.length}" else "") +
                    (if (t.prefix.isNotEmpty()) " e inicio ${t.prefix} (lee ${plain.take(t.prefix.length)})" else "")
            }
            result.text = why.joinToString("\n")
            return
        }
        result.text = try {
            val r = ProfileEngine.parse(p, f, code)
            val lines = mutableListOf("Tipo:      " + f.name.ifBlank { "Tipo ${p.formats.indexOf(f) + 1}" })
            p.activeVariant?.let { lines += "Variante:  ${it.name}" }
            if (r.article.isNotEmpty()) lines += "Artículo:  ${r.article}"
            r.weightText?.let { lines += "Peso:      $it kg" }
            if (r.lot.isNotEmpty()) lines += "Lote:      ${r.lot}"
            if (r.expiry.isNotEmpty()) lines += "Vence:     ${Label.formatExpiry(r.expiry)}"
            if (r.output.isNotEmpty()) {
                // Los espacios de relleno se ven como · para poder contarlos.
                lines += ""
                lines += "Código para el WMS (${r.output.length} caracteres):"
                lines += r.output.replace(' ', '·')
            }
            lines.joinToString("\n")
        } catch (e: ProfileEngine.ProfileError) {
            "Error: " + e.message
        }
    }

    private fun save() {
        val p = read()
        val problems = ProfileEngine.problems(p)
        if (problems.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Falta completar")
                .setMessage(problems.joinToString("\n") { "· $it" })
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val all = s.profiles
        s.profiles = if (all.any { it.id == p.id }) all.map { if (it.id == p.id) p else it } else all + p
        toast("Perfil guardado")
        finish()
    }

    private fun delete() {
        AlertDialog.Builder(this)
            .setTitle("Eliminar perfil")
            .setMessage("Se elimina \"${existing?.name}\" de este terminal.")
            .setPositiveButton("Eliminar") { _, _ ->
                s.profiles = s.profiles.filterNot { it.id == profileId }
                finish()
            }
            .setNegativeButton(R.string.cancelar, null)
            .show()
    }
}
