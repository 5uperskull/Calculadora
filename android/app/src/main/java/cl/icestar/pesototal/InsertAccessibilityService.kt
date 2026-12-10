package cl.icestar.pesototal

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Como termino el paso 2 (el peso) de una etiqueta de cliente. */
enum class SendStep { WRITTEN, WRITTEN_NO_ENTER, ERROR_SCREEN, TIMEOUT }

/**
 * Escribe el total en el campo enfocado y, si se activa, lee el peso pedido de
 * la pantalla del WMS.
 *
 * Pensado para quedarse encendido todo el turno. Tener que apagarlo y
 * encenderlo a mano para que algo funcione era sintoma de que estorbaba: por
 * eso hace el minimo trabajo en el hilo principal y descarta todo evento que no
 * le toca.
 */
class InsertAccessibilityService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())

    // Recorrer el arbol son llamadas entre procesos: fuera del hilo principal,
    // para que nunca compitan con el teclado.
    private val worker = HandlerThread("peso-lectura").apply { start() }
    private val background = Handler(worker.looper)
    private val scan = Runnable { scanForTarget() }
    private val checkWeight = Runnable { checkWeightScreen() }
    private val weightTimeout = Runnable { finishSend(SendStep.TIMEOUT, "") }

    /** Peso que espera la pantalla del peso tras enviar el codigo de un cliente. */
    private class Pending(val code: String, val weight: String, val screenText: String)

    @Volatile
    private var pending: Pending? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        applyScope(PesoApp.instance.settings.readsScreen)
    }

    override fun onDestroy() {
        background.removeCallbacks(scan)
        background.removeCallbacks(checkWeight)
        background.removeCallbacks(weightTimeout)
        worker.quitSafely()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val settings = PesoApp.instance.settings
        // Esperando la pantalla del peso: cada cambio del WMS se revisa, y la
        // lectura del objetivo no estorba mientras tanto.
        if (pending != null) {
            if (event.packageName?.toString() == packageName) return
            background.removeCallbacks(checkWeight)
            background.postDelayed(checkWeight, WEIGHT_SETTLE_MS)
            return
        }
        if (!settings.readsScreen) return

        val pkg = event.packageName?.toString().orEmpty()
        // La propia burbuja genera eventos al redibujarse: cada relectura
        // provocaba otro redibujado y otra relectura.
        if (pkg == packageName) return
        val wms = settings.wmsPackage
        if (wms.isNotEmpty() && pkg != wms) return

        // Cada tecla escrita en el WMS es un cambio de contenido. Releer la
        // pantalla por eso compite con el teclado y no aporta nada: el peso
        // pedido no cambia mientras el operario escribe.
        val typing = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.className?.toString()?.contains("EditText") == true
        if (typing) return

        background.removeCallbacks(scan)
        background.postDelayed(scan, SCAN_DEBOUNCE_MS)
    }

    /** Corre en el hilo de fondo; solo el resultado vuelve al principal. */
    private fun scanForTarget() {
        val settings = PesoApp.instance.settings
        val texts = readScreenTexts(120)

        // El articulo va antes que el peso: asi, cuando llegan los dos, la
        // burbuja ya compara el objetivo contra la suma del articulo correcto.
        val article = TargetScraper.findArticle(texts).takeIf { settings.screenArticleRead }
        if (article != null && article != settings.screenArticle) {
            main.post {
                settings.screenArticle = article
                onArticleDetected?.invoke(article)
            }
        }

        if (!settings.screenTarget) return
        val found = TargetScraper.findTarget(texts, settings.targetAnchor) ?: return
        // Un peso imposible es un numero mal leido, no un pedido raro.
        if (found <= 0.0 || found > WeightParser.MAX_KG) return
        clearPrefilled(TargetScraper.findArticle(texts).orEmpty(), found)
        if (found == settings.targetKg) return
        main.post {
            settings.targetKg = found
            onTargetDetected?.invoke(found)
        }
    }

    /** Ultimo campo vaciado: no se vuelve a tocar mientras se escribe en el. */
    private var cleared: AccessibilityNodeInfo? = null

    /**
     * El WMS precarga un valor en el campo del peso, y un Enter por reflejo
     * lo confirmaba. Se vacia una vez por campo: cuando el WMS pide el peso de
     * nuevo trae un campo nuevo, y el que el operario esta llenando no se toca.
     *
     * La pantalla de confirmar articulo es igual a la del peso, asi que se
     * mira el CONTENIDO del campo: solo se vacia si trae la cantidad pendiente,
     * nunca el articulo (aunque sea de pocos digitos) ni una etiqueta.
     *
     * ponytail: si el WMS reusara el mismo campo entre pantallas, la segunda
     * vez no se vaciaria; se veria al probar y habria que comparar el texto.
     */
    private fun clearPrefilled(article: String, pending: Double) {
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        if (!node.isEditable || node == cleared) return
        if (node.text.isNullOrEmpty()) {
            cleared = node
            return
        }
        if (!TargetScraper.isPrefilledWeight(node.text.toString(), article, pending)) return
        val empty = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        // Los campos web rechazan SET_TEXT a menudo: se selecciona todo y se corta.
        val done = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, empty) || run {
            val all = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, node.text.length)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all) &&
                node.performAction(AccessibilityNodeInfo.ACTION_CUT)
        }
        if (done) cleared = node
    }

    private fun awaitWeight(code: String, weight: String, screenText: String) {
        background.post {
            pending = Pending(code, weight, screenText)
            applyScope(true)
            background.removeCallbacks(weightTimeout)
            background.postDelayed(weightTimeout, WEIGHT_TIMEOUT_MS)
            background.postDelayed(checkWeight, WEIGHT_SETTLE_MS)
        }
    }

    /**
     * Corre en el hilo de fondo tras cada cambio del WMS. Un error en pantalla
     * cancela: el peso NUNCA se escribe encima de un aviso. La pantalla del
     * peso se reconoce porque trae su texto y el cursor ya no esta sobre el
     * codigo recien enviado.
     */
    private fun checkWeightScreen() {
        val p = pending ?: return
        val texts = readScreenTexts(120)
        val error = texts.firstOrNull { t -> ERROR_WORDS.any { t.contains(it, ignoreCase = true) } }
        if (error != null) {
            finishSend(SendStep.ERROR_SCREEN, error)
            return
        }
        if (p.screenText.isNotBlank() && texts.none { it.contains(p.screenText, ignoreCase = true) }) return
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        if (!node.isEditable || node.text?.toString() == p.code) return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, p.weight)
        }
        val written = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) ||
            pasteInto(this, node, p.weight)
        if (!written) return
        finishSend(if (pressEnter(node)) SendStep.WRITTEN else SendStep.WRITTEN_NO_ENTER, p.weight)
    }

    private fun finishSend(step: SendStep, detail: String) {
        if (pending == null) return
        pending = null
        background.removeCallbacks(checkWeight)
        background.removeCallbacks(weightTimeout)
        applyScope(PesoApp.instance.settings.readsScreen)
        main.post { onSendStep?.invoke(step, detail) }
    }

    override fun onInterrupt() = Unit

    companion object {
        @Volatile
        private var instance: InsertAccessibilityService? = null

        val isRunning: Boolean get() = instance != null

        /** Lo llena TallyService para llevar el objetivo detectado a la burbuja. */
        var onTargetDetected: ((Double) -> Unit)? = null

        /** Igual que [onTargetDetected], para el articulo que pide el WMS. */
        var onArticleDetected: ((String) -> Unit)? = null

        private const val SCAN_DEBOUNCE_MS = 600L

        /** Espera tras un cambio de pantalla antes de mirar: el foco se asienta. */
        private const val WEIGHT_SETTLE_MS = 200L

        /** Sin pantalla del peso en este plazo, se cancela y se avisa. */
        private const val WEIGHT_TIMEOUT_MS = 4000L

        /** Avisos del WMS que cancelan el peso pendiente. */
        private val ERROR_WORDS = listOf(
            "no existe", "mal formatead", "error", "exceso", "inválid", "invalid", "no pertenece"
        )

        /** Lo llena TallyService: el resultado del peso pendiente va a la burbuja. */
        var onSendStep: ((SendStep, String) -> Unit)? = null

        /**
         * Paso 1 de una etiqueta de cliente: escribe el codigo transformado en
         * el campo del WMS y confirma con Enter. Si trae peso, queda esperando
         * la pantalla del peso (paso 2).
         *
         * @return false si no hay campo con el cursor o no se pudo confirmar.
         */
        fun sendLabel(code: String, weight: String?, screenText: String): Boolean {
            val svc = instance ?: return false
            if (!setFocusedText(code)) return false
            val node = svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (node == null || !pressEnter(node)) return false
            if (weight != null) svc.awaitWeight(code, weight, screenText)
            return true
        }

        /**
         * Enter del teclado sobre el campo. Existe desde Android 11, que es lo
         * que traen las Zebra MC3401; en uno mas viejo no hay forma limpia.
         */
        private fun pressEnter(node: AccessibilityNodeInfo): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)

        /**
         * Amplia o reduce el alcance en caliente. Declarado en XML solo escucha
         * el foco de entrada; los cambios de pantalla se piden aqui, y solo si
         * el cliente encendio la lectura del objetivo o la del articulo.
         */
        fun applyScope(readScreen: Boolean) {
            val svc = instance ?: return
            val info = svc.serviceInfo ?: return
            val extra = if (readScreen) {
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            } else {
                0
            }
            info.eventTypes = AccessibilityEvent.TYPE_VIEW_FOCUSED or extra
            svc.serviceInfo = info
        }

        /** Paquete de la ventana activa: el WMS, si se pide desde la burbuja. */
        fun activePackage(): String? {
            val root = instance?.rootInActiveWindow ?: return null
            return try {
                root.packageName?.toString()
            } finally {
                @Suppress("DEPRECATION")
                root.recycle()
            }
        }

        /**
         * Escribe el total en el campo enfocado.
         *
         * Primero SET_TEXT. Los campos de pagina web lo rechazan a menudo, asi
         * que si falla se selecciona el contenido y se pega: reemplaza el valor
         * que el WMS deja precargado y seleccionado.
         */
        fun setFocusedText(text: String): Boolean {
            val svc = instance ?: return false
            val node = svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            return try {
                if (!node.isEditable) return false
                val args = Bundle().apply {
                    putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text
                    )
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
                pasteInto(svc, node, text)
            } finally {
                @Suppress("DEPRECATION")
                node.recycle()
            }
        }

        private fun pasteInto(ctx: Context, node: AccessibilityNodeInfo, text: String): Boolean {
            if (!copy(ctx, text)) return false
            val length = node.text?.length ?: 0
            val selection = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, length)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }

        /**
         * Escribir al portapapeles funciona sin foco: Android 10+ restringe
         * LEERLO, no escribirlo. No hace falta robarle el foco a nadie, y
         * robarlo era justo lo que dejaba el teclado del WMS sin campo.
         */
        fun copy(ctx: Context, text: String): Boolean = try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("peso", text))
            true
        } catch (e: Exception) {
            false
        }

        /**
         * Textos visibles en la ventana activa. Puntual: no se suscribe a nada,
         * solo mira el arbol en el instante en que se pide.
         */
        fun readScreenTexts(limit: Int = 60): List<String> {
            val svc = instance ?: return emptyList()
            val root = svc.rootInActiveWindow ?: return emptyList()
            val out = LinkedHashSet<String>()
            try {
                collect(root, out, limit, depth = 0)
            } finally {
                @Suppress("DEPRECATION")
                root.recycle()
            }
            return out.toList()
        }

        private fun collect(
            node: AccessibilityNodeInfo,
            out: MutableSet<String>,
            limit: Int,
            depth: Int
        ) {
            // Tope de profundidad y de resultados: un arbol de pagina web puede
            // tener miles de nodos.
            if (out.size >= limit || depth > 24) return
            val text = (node.text ?: node.contentDescription)?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.length <= 80) out += text
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try {
                    collect(child, out, limit, depth + 1)
                } finally {
                    @Suppress("DEPRECATION")
                    child.recycle()
                }
            }
        }
    }
}
