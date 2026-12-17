package cl.icestar.pesototal

import android.content.Context

/** Todas las perillas en un solo lugar. Nada aqui obliga a recompilar. */
class Settings(ctx: Context) {

    private val p = ctx.applicationContext.getSharedPreferences("peso", Context.MODE_PRIVATE)

    private fun str(k: String, d: String) = p.getString(k, d) ?: d
    private fun put(k: String, v: Any) = p.edit().apply {
        when (v) {
            is String -> putString(k, v)
            is Int -> putInt(k, v)
            is Boolean -> putBoolean(k, v)
            else -> throw IllegalArgumentException("Tipo no soportado: " + v.javaClass)
        }
    }.apply()

    /** Accion del intent que emite el lector. La define el perfil del terminal. */
    var scanAction: String
        get() = str("scanAction", DEFAULT_ACTION)
        set(v) = put("scanAction", v)

    /** Nombre del extra que trae el codigo. Cambia entre Zebra y Honeywell. */
    var scanExtra: String
        get() = str("scanExtra", ZEBRA_EXTRA)
        set(v) = put("scanExtra", v)

    /** Recorte de respaldo cuando el codigo no trae el AI 310n. */
    var offset: Int
        get() = p.getInt("offset", WeightParser.DEFAULT_OFFSET)
        set(v) = put("offset", v)

    var len: Int
        get() = p.getInt("len", WeightParser.DEFAULT_LEN)
        set(v) = put("len", v)

    var comma: Boolean
        get() = p.getBoolean("comma", true)
        set(v) = put("comma", v)

    // Los pesos se guardan como texto y no como Float: 2000,001 kg ya roza la
    // precision de un float, y aqui el redondeo silencioso no es aceptable.
    private fun dbl(k: String, d: Double) = str(k, d.toString()).toDoubleOrNull() ?: d

    /** Peso que pide el WMS para la tarea en curso. 0 = sin objetivo. */
    var targetKg: Double
        get() = dbl("targetKg", 0.0)
        set(v) = put("targetKg", v.toString())

    /**
     * Que suma se muestra, se compara con el objetivo y se inserta: una cadena
     * articulo|lote|vencimiento, un articulo solo, o [Label.ALL].
     */
    var selection: String
        get() = str("selection", Label.ALL)
        set(v) = put("selection", v)

    /** Articulo que pide la pantalla del WMS. "" = no se leyo ninguno. */
    var screenArticle: String
        get() = str("screenArticle", "")
        set(v) = put("screenArticle", v)

    /**
     * Cuanto puede quedar corto el pedido y contar como completo.
     *
     * Clave nueva a proposito: la vieja era un margen simetrico de 0,5 kg, y
     * reutilizarla dejaria ese 0,5 con el significado nuevo en los equipos que
     * ya habian guardado ajustes.
     */
    var toleranceKg: Double
        get() = dbl("toleranceBelowKg", Target.DEFAULT_TOLERANCE_KG)
        set(v) = put("toleranceBelowKg", v.toString())

    /**
     * Veces que se inserta el mismo total por tarea. El WMS pide el peso,
     * lo procesa, y lo vuelve a pedir: por defecto, dos.
     */
    var insertsPerTask: Int
        get() = p.getInt("insertsPerTask", 2)
        set(v) = put("insertsPerTask", v.coerceIn(1, 2))

    /** Inserciones ya hechas de la tarea en curso. Sobrevive a un reinicio. */
    var insertsDone: Int
        get() = p.getInt("insertsDone", 0)
        set(v) = put("insertsDone", v)

    /**
     * Paquete de la app del WMS, aprendido en la primera captura desde la
     * burbuja. Sirve para ignorar los eventos de cualquier otra app.
     */
    var wmsPackage: String
        get() = str("wmsPackage", "")
        set(v) = put("wmsPackage", v)

    /** Cuanto antes del objetivo empieza el aviso de cercania. */
    var nearKg: Double
        get() = dbl("nearKg", Target.DEFAULT_NEAR_KG)
        set(v) = put("nearKg", v.toString())

    /**
     * Leer el objetivo desde la pantalla del WMS.
     *
     * Apagado por defecto y a proposito: encenderlo amplia el alcance real del
     * servicio de accesibilidad, que declarado solo escucha el foco de entrada.
     * Es una decision del cliente, no un default.
     */
    var screenTarget: Boolean
        get() = p.getBoolean("screenTarget", false)
        set(v) = put("screenTarget", v)

    /**
     * Leer el articulo que pide la pantalla del WMS y sumar solo ese.
     * Separado de [screenTarget]: se puede leer el peso sin el articulo y al
     * reves. Apagado por defecto, igual que la lectura del peso.
     */
    var screenArticleRead: Boolean
        get() = p.getBoolean("screenArticleRead", false)
        set(v) = put("screenArticleRead", v)

    /** Alguna de las dos lecturas de pantalla esta encendida. */
    val readsScreen: Boolean get() = screenTarget || screenArticleRead

    /** Perfiles de etiquetas de clientes, en JSON. "" = los de fabrica. */
    var profilesJson: String
        get() = str("profiles", "")
        set(v) = put("profiles", v)

    /** Siempre con la etiqueta propia al final. Un JSON roto vuelve a fabrica. */
    var profiles: List<LabelProfile>
        get() {
            val list = ProfileStore.decodeOrDefaults(profilesJson)
            // Terminales que ya tenian perfiles reciben Carnicos una sola vez;
            // si luego lo borran, no vuelve.
            if (p.getBoolean("seedCarnicos", false)) return list
            put("seedCarnicos", true)
            if (profilesJson.isBlank() || list.any { it.id == "carnicos" }) return list
            return (list + LabelProfile.carnicos()).also { profiles = it }
        }
        set(v) {
            profilesJson = ProfileStore.encode(v)
        }

    /** Perfil con el que trabaja la burbuja en SUMA. Por defecto, la suma de siempre. */
    var activeProfileId: String
        get() = str("activeProfile", LabelProfile.OWN_ID)
        set(v) = put("activeProfile", v)

    /** Si el perfil elegido se borro, vuelve a la suma de siempre. */
    val activeProfile: LabelProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: LabelProfile.own()

    /**
     * Respaldo: la app envia el codigo del cliente pero NO escribe el peso; el
     * operario lo teclea (por ejemplo, si pesa en bascula).
     */
    var manualWeight: Boolean
        get() = p.getBoolean("manualWeight", false)
        set(v) = put("manualWeight", v)

    /** Texto de la pantalla del WMS que precede al peso pedido. */
    var targetAnchor: String
        get() = str("targetAnchor", TargetScraper.DEFAULT_ANCHOR)
        set(v) = put("targetAnchor", v)

    /** Boton de camara en la burbuja. En una RF con lector sobra. */
    var cameraEnabled: Boolean
        get() = p.getBoolean("cameraEnabled", true)
        set(v) = put("cameraEnabled", v)

    /** Aviso hablado en duplicados y errores de lectura. */
    var sound: Boolean
        get() = p.getBoolean("sound", true)
        set(v) = put("sound", v)

    /** Opacidad de la burbuja, en porcentaje. */
    var alpha: Int
        get() = p.getInt("alpha", 75)
        set(v) = put("alpha", v.coerceIn(20, 100))

    var edgeBar: Boolean
        get() = p.getBoolean("edgeBar", false)
        set(v) = put("edgeBar", v)

    /**
     * En modo SUMA, apagar la salida de teclado del lector para que el codigo
     * no se escriba en el textbox del WMS. Apagado por defecto: si el terminal
     * no acepta el cambio, el operario tiene que darse cuenta de que sigue
     * escribiendose, no descubrirlo despues.
     */
    var cutKeystroke: Boolean
        get() = p.getBoolean("cutKeystroke", true)
        set(v) = put("cutKeystroke", v)

    /** Perfil de DataWedge asociado al WMS: es el que se modifica en caliente. */
    var profileWms: String
        get() = str("profileWms", DataWedge.PROFILE0)
        set(v) = put("profileWms", v)

    /** false = el escaneo va al WMS. true = alimenta la suma. */
    var sumMode: Boolean
        get() = p.getBoolean("sumMode", false)
        set(v) = put("sumMode", v)

    var resetAfterInsert: Boolean
        get() = p.getBoolean("resetAfterInsert", true)
        set(v) = put("resetAfterInsert", v)

    /** Ultima lectura de pantalla hecha desde la burbuja, para verla en Ajustes. */
    var lastScreenTexts: String
        get() = str("lastScreenTexts", "")
        set(v) = put("lastScreenTexts", v)

    /** Respuesta de DataWedge al ultimo corte de teclado. Para Ajustes. */
    var lastDataWedgeResult: String
        get() = str("lastDataWedgeResult", "")
        set(v) = put("lastDataWedgeResult", v)

    /** Claves del ultimo intent recibido. Solo para diagnosticar en Ajustes. */
    var lastIntentKeys: String
        get() = str("lastIntentKeys", "")
        set(v) = put("lastIntentKeys", v)

    var bubbleX: Int
        get() = p.getInt("bubbleX", 0)
        set(v) = put("bubbleX", v)

    var bubbleY: Int
        get() = p.getInt("bubbleY", 240)
        set(v) = put("bubbleY", v)

    fun tallyStore(): Tally.Store = object : Tally.Store {
        override fun load(): String? = p.getString("tally", null)
        override fun save(data: String) = p.edit().putString("tally", data).apply()
    }

    companion object {
        const val DEFAULT_ACTION = "cl.icestar.pesototal.SCAN"
        const val ZEBRA_EXTRA = "com.symbol.datawedge.data_string"
        const val HONEYWELL_EXTRA = "data"
        const val HONEYWELL_EXTRA_ALT = "com.honeywell.aidc.EXTRA_BARCODE_DATA"
    }
}
