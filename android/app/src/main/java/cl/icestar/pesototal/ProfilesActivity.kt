package cl.icestar.pesototal

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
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
        setPadding(0, dp(18), 0, dp(4))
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

private fun Context.toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

/** Lista de perfiles: activar, ordenar por prioridad, editar, copiar a otro terminal. */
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
                "En modo SUMA cada escaneo se reconoce con el primer perfil activo que calce, " +
                    "de arriba hacia abajo. La etiqueta propia va siempre al final.",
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
        s.profiles.forEachIndexed { index, p -> list.addView(row(p, index)) }
    }

    private fun row(p: LabelProfile, index: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card_light)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        texts.addView(label(p.name, 16f, R.color.corp_navy, bold = true))
        texts.addView(label(describe(p), 12f, R.color.corp_muted))
        row.addView(texts)
        // Subir de prioridad: solo entre clientes; la propia no se mueve.
        if (!p.isOwn && index > 0) {
            val up = Button(this).apply {
                text = "▲"
                setBackgroundResource(R.drawable.bg_button_light)
                setOnClickListener { moveUp(p.id) }
            }
            row.addView(up, LinearLayout.LayoutParams(dp(44), dp(40)))
        }
        row.addView(CheckBox(this).apply {
            isChecked = p.enabled
            setOnCheckedChangeListener { _, on ->
                s.profiles = s.profiles.map { if (it.id == p.id) it.copy(enabled = on) else it }
            }
        })
        if (!p.isOwn) row.setOnClickListener { edit(p.id) }
        return row
    }

    private fun describe(p: LabelProfile): String {
        if (p.isOwn) return "Suma el peso de la etiqueta 92 (lo de siempre)"
        val parts = mutableListOf(
            if (p.action == LabelProfile.Action.ENVIAR) "Envía al WMS" else "Suma el peso"
        )
        if (p.length > 0) parts += "${p.length} caracteres"
        if (p.prefix.isNotEmpty()) parts += "empieza con ${p.prefix}"
        return parts.joinToString(" · ")
    }

    private fun moveUp(profileId: String) {
        val profiles = s.profiles.toMutableList()
        val i = profiles.indexOfFirst { it.id == profileId }
        if (i <= 0) return
        profiles.add(i - 1, profiles.removeAt(i))
        s.profiles = profiles
        render()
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

    private lateinit var name: EditText
    private lateinit var enabled: CheckBox
    private lateinit var sum: RadioButton
    private lateinit var length: EditText
    private lateinit var prefix: EditText
    private val slices = LinkedHashMap<String, Pair<EditText, EditText>>()
    private lateinit var weightLast: EditText
    private lateinit var weightDecimals: EditText
    private lateinit var comma: CheckBox
    private lateinit var lotFormat: EditText
    private lateinit var expiryFormat: EditText
    private lateinit var template: EditText
    private lateinit var screenText: EditText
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

        val (scroll, col) = page()
        col.addView(label(if (existing == null) "Nuevo perfil" else p.name, 22f, R.color.corp_navy, bold = true))

        col.addView(section("CÓMO SE RECONOCE"))
        name = input("Nombre del cliente o etiqueta", p.name).also { col.addView(it) }
        enabled = CheckBox(this).apply {
            text = "Activo"
            isChecked = p.enabled
        }.also { col.addView(it) }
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
        length = input("Largo exacto del código (vacío = cualquiera)", num(p.length), numeric = true)
            .also { col.addView(it) }
        prefix = input("Empieza con (opcional)", p.prefix, mono = true).also { col.addView(it) }

        col.addView(section("POSICIONES (DESDE = PRIMER CARÁCTER, CONTANDO DESDE 1)"))
        sliceRow(col, "serie", "Serie de la caja", p.serial)
        sliceRow(col, "articulo", "Artículo", p.article)
        sliceRow(col, "peso", "Peso", p.weight)
        sliceRow(col, "lote", "Lote", p.lot)
        sliceRow(col, "diasVida", "Días de vida útil", p.shelfDays)
        sliceRow(col, "vence", "Vencimiento escrito en la etiqueta", p.expiry)

        col.addView(section("PESO"))
        weightLast = input("Tomar solo los últimos N dígitos (vacío = todos)", num(p.weightLastDigits), numeric = true)
            .also { col.addView(it) }
        weightDecimals = input("Decimales del peso (2: 02738 = 27,38)", p.weightDecimals.toString(), numeric = true)
            .also { col.addView(it) }
        comma = CheckBox(this).apply {
            text = "El WMS recibe el peso con coma (27,38) en vez de punto (27.38)"
            isChecked = p.decimalComma
        }.also { col.addView(it) }

        col.addView(section("FECHAS"))
        lotFormat = input("El lote es una fecha con formato… (ej. ddMMyyyy; vacío si no)", p.lotDateFormat, mono = true)
            .also { col.addView(it) }
        expiryFormat = input("Formato del vencimiento escrito (ej. yyMMdd)", p.expiryFormat, mono = true)
            .also { col.addView(it) }
        col.addView(
            label(
                "Si la etiqueta no trae vencimiento, se calcula: fecha del lote + días de vida útil.",
                12f, R.color.corp_muted
            )
        )

        col.addView(section("ENVÍO AL WMS"))
        template = input("Plantilla del código para el WMS", p.template, mono = true).also { col.addView(it) }
        col.addView(
            label(
                "Usa {serie} {articulo} {lote} {vence} {peso} {codigo}. " +
                    "{lote:20} rellena con espacios a la izquierda hasta 20; " +
                    "{articulo:014} rellena con ceros hasta 14. El vencimiento sale como AAMMDD.",
                12f, R.color.corp_muted
            )
        )
        screenText = input("Texto de la pantalla donde el WMS pide el peso", p.weightScreenText)
            .also { col.addView(it) }

        col.addView(section("PROBAR CON UNA ETIQUETA"))
        test = input("Escanea o pega una etiqueta", "", mono = true).also { col.addView(it) }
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

    private fun num(v: Int) = if (v == 0) "" else v.toString()

    private fun sliceRow(col: LinearLayout, key: String, title: String, current: LabelProfile.Slice?) {
        col.addView(label(title, 13f, R.color.corp_navy, bold = true).apply { setPadding(0, dp(10), 0, 0) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val from = input("Desde", current?.start?.toString().orEmpty(), numeric = true)
        val len = input("Largo", current?.len?.toString().orEmpty(), numeric = true)
        row.addView(from, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
        row.addView(len, LinearLayout.LayoutParams(0, WRAP, 1f))
        col.addView(row)
        slices[key] = from to len
    }

    private fun int(e: EditText, default: Int = 0) = e.text.toString().trim().toIntOrNull() ?: default

    private fun slice(key: String): LabelProfile.Slice? {
        val (from, len) = slices.getValue(key)
        val start = int(from)
        val size = int(len)
        return if (start > 0 && size > 0) LabelProfile.Slice(start, size) else null
    }

    private fun read() = LabelProfile(
        id = profileId,
        name = name.text.toString().trim(),
        enabled = enabled.isChecked,
        action = if (sum.isChecked) LabelProfile.Action.SUMAR else LabelProfile.Action.ENVIAR,
        length = int(length),
        prefix = prefix.text.toString().trim(),
        serial = slice("serie"),
        article = slice("articulo"),
        weight = slice("peso"),
        weightLastDigits = int(weightLast),
        weightDecimals = int(weightDecimals, 2),
        lot = slice("lote"),
        lotDateFormat = lotFormat.text.toString().trim(),
        shelfDays = slice("diasVida"),
        expiry = slice("vence"),
        expiryFormat = expiryFormat.text.toString().trim().ifEmpty { "yyMMdd" },
        template = template.text.toString().trim(),
        decimalComma = comma.isChecked,
        weightScreenText = screenText.text.toString().trim()
    )

    private fun runTest() {
        val p = read()
        val code = WeightParser.clean(test.text.toString())
        if (code.isEmpty()) {
            result.text = "Escanea o pega una etiqueta primero."
            return
        }
        if (!ProfileEngine.matches(p.copy(enabled = true), code)) {
            val why = mutableListOf("No calza con este perfil.", "Largo leído: ${code.length}")
            if (p.length > 0) why += "El perfil pide largo ${p.length}"
            if (p.prefix.isNotEmpty()) why += "Empieza con ${code.take(p.prefix.length)}; el perfil pide ${p.prefix}"
            result.text = why.joinToString("\n")
            return
        }
        result.text = try {
            val r = ProfileEngine.parse(p, code)
            val lines = mutableListOf<String>()
            if (r.serial.isNotEmpty()) lines += "Serie:     ${r.serial}"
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
