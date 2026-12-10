package cl.icestar.pesototal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Sostiene la burbuja y la escucha del lector.
 *
 * El receiver va registrado en codigo, no en el manifiesto: desde Android 8 un
 * receiver del manifiesto no recibe acciones personalizadas, y la del lector lo
 * es. Por eso hace falta un servicio vivo, y por eso la notificacion.
 */
class TallyService : Service() {

    private lateinit var settings: Settings
    private lateinit var tally: Tally
    private var overlay: OverlayController? = null
    private var receiver: ScanReceiver? = null
    private var dataWedgeReceiver: BroadcastReceiver? = null
    private var changeListener: (() -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        settings = PesoApp.instance.settings
        tally = PesoApp.instance.tally

        Voice.start(this)
        listenToDataWedge()
        createChannel()
        startForeground(NOTIF_ID, buildNotification())

        // Arranque seguro: si el proceso murio en modo SUMA, el perfil quedo
        // sin teclado y el WMS no podria escanear. Se vuelve siempre a WMS.
        settings.sumMode = false
        restoreKeystroke()

        overlay = OverlayController(this, tally, settings).also {
            it.onExit = { stopSelf() }
            it.show()
        }
        InsertAccessibilityService.onTargetDetected = { kg -> overlay?.onTargetDetected(kg) }
        InsertAccessibilityService.onArticleDetected = { a -> overlay?.onArticleDetected(a) }
        InsertAccessibilityService.onSendStep = { step, detail -> overlay?.onSendStep(step, detail) }
        cameraHandler = { raw -> onScan(raw, fromCamera = true) }
        settingsChanged = { overlay?.refresh() }

        receiver = ScanReceiver(
            onScan = { raw -> onScan(raw) },
            onUnknown = { keys -> overlay?.onUnknownIntent(keys) }
        )
        // La categoria DEFAULT va a proposito: si DataWedge la pone en el
        // intent y el filtro no la tiene, el broadcast no llega nunca. Que al
        // filtro le sobre una categoria no estorba; que le falte, si.
        val filter = IntentFilter(settings.scanAction).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        ContextCompat.registerReceiver(
            this, receiver, filter, ContextCompat.RECEIVER_EXPORTED
        )

        changeListener = tally.onChange { updateNotification() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        isRunning = false
        InsertAccessibilityService.onTargetDetected = null
        InsertAccessibilityService.onArticleDetected = null
        InsertAccessibilityService.onSendStep = null
        cameraHandler = null
        settingsChanged = null
        Voice.stop()
        restoreKeystroke()
        changeListener?.let { tally.removeChange(it) }
        changeListener = null
        receiver?.let { runCatching { unregisterReceiver(it) } }
        dataWedgeReceiver?.let { runCatching { unregisterReceiver(it) } }
        dataWedgeReceiver = null
        receiver = null
        overlay?.hide()
        overlay = null
        super.onDestroy()
    }

    /**
     * DataWedge contesta si acepto el corte de teclado. Un perfil mal escrito
     * o un comando rechazado antes no se notaba; ahora sale en la burbuja.
     */
    private fun listenToDataWedge() {
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val (ok, detail) = DataWedge.describeResult(intent) ?: return
                val label = getString(if (ok) R.string.dw_ok else R.string.dw_rechazado)
                settings.lastDataWedgeResult =
                    if (detail.isBlank()) label else "$label · $detail"
                if (!ok) overlay?.onDataWedgeFailed(detail)
            }
        }
        val filter = IntentFilter(DataWedge.RESULT_ACTION).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        ContextCompat.registerReceiver(this, listener, filter, ContextCompat.RECEIVER_EXPORTED)
        dataWedgeReceiver = listener
    }

    /** Nunca dejar el lector sin teclado si nosotros ya no estamos. */
    private fun restoreKeystroke() {
        if (settings.cutKeystroke) {
            DataWedge.setKeystrokeOutput(this, settings.profileWms, true)
        }
    }

    /**
     * @param fromCamera la camara siempre suma: no hay campo del WMS al que
     * mandar el codigo, asi que el modo WMS no tiene sentido para ella.
     */
    private fun onScan(raw: String, fromCamera: Boolean = false) {
        // En modo WMS el codigo del lector es del WMS: no lo tocamos.
        if (!settings.sumMode && !fromCamera) return

        // Primero los perfiles de clientes, en orden; la etiqueta propia al
        // final, porque su lectura de respaldo calzaria con cualquier codigo.
        val profiles = settings.profiles
        val code = WeightParser.clean(raw)
        when (val outcome = ProfileEngine.identify(profiles, code)) {
            is ProfileEngine.Outcome.Ok -> {
                onClientLabel(outcome.parsed)
                return
            }
            is ProfileEngine.Outcome.Bad -> {
                overlay?.onProfileError(outcome.profile.name, outcome.reason)
                return
            }
            ProfileEngine.Outcome.NoMatch -> Unit
        }
        if (profiles.none { it.isOwn && it.enabled }) {
            overlay?.onNoProfile(code)
            return
        }

        val result = WeightParser.parse(raw, settings.offset, settings.len)
        if (result == null) {
            overlay?.onScanRejected(code)
            return
        }
        addToSum(result.kg, result.code, Label.parse(result.code)?.key.orEmpty())
    }

    private fun onClientLabel(parsed: ProfileEngine.Parsed) {
        if (parsed.profile.action == LabelProfile.Action.SUMAR) {
            val kg = parsed.kg
            if (kg == null || kg <= 0.0) overlay?.onScanRejected(parsed.code)
            else addToSum(kg, parsed.code, parsed.chain)
            return
        }
        // Una caja ya enviada no se manda dos veces: el WMS la contaria doble.
        if (tally.snapshot().any { !it.manual && it.code == parsed.code }) {
            overlay?.onAlreadySent(parsed.profile.name)
            return
        }
        val weight = parsed.weightText?.takeIf { (parsed.kg ?: 0.0) > 0.0 }
        val auto = weight?.takeUnless { settings.manualWeight }
        if (!InsertAccessibilityService.sendLabel(parsed.output, auto, parsed.profile.weightScreenText)) {
            overlay?.onSendFailed(parsed.profile.name)
            return
        }
        // La burbuja lleva la cuenta de cajas y kilos recibidos por cadena.
        parsed.kg?.let {
            tally.add(it, parsed.code, parsed.chain)
            settings.selection = parsed.chain
        }
        overlay?.onLabelSent(parsed.profile.name, weight, auto == null && weight != null)
    }

    private fun addToSum(kg: Double, code: String, chain: String) {
        val repeated = !tally.add(kg, code, chain)

        // Con articulo pedido en pantalla la suma es la de ese articulo, sea
        // cual sea el lote; otro articulo queda en su propia cadena y avisa.
        // Sin articulo pedido, la burbuja sigue a la ultima cadena leida.
        val wanted = settings.screenArticle
        if (wanted.isNotEmpty()) {
            settings.selection = wanted
            if (!Label.matches(chain, wanted)) {
                overlay?.onOtherArticle(chain, wanted)
                return
            }
        } else {
            settings.selection = chain
        }
        if (repeated) overlay?.onDuplicate() else overlay?.onScanAdded(kg)
    }

    // ------------------------------------------------------------- notificacion

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL, getString(R.string.canal_burbuja), NotificationManager.IMPORTANCE_LOW
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_bubble)
            .setContentTitle(
                getString(
                    R.string.notif_total,
                    WeightParser.format(tally.total(settings.selection), settings.comma),
                    tally.count(settings.selection)
                )
            )
            .setContentText(
                getString(if (settings.sumMode) R.string.modo_suma_largo else R.string.modo_wms_largo)
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    companion object {
        private const val CHANNEL = "burbuja"
        private const val NOTIF_ID = 1

        @Volatile
        private var cameraHandler: ((String) -> Unit)? = null

        @Volatile
        private var settingsChanged: (() -> Unit)? = null

        /**
         * Los interruptores del menu del operario aplican al instante: reiniciar
         * la burbuja por cada uno le borraria el modo SUMA a mitad de tarea.
         */
        fun notifySettingsChanged() {
            settingsChanged?.invoke()
        }

        /** false = la burbuja no esta corriendo y nadie recibe el codigo. */
        fun handleCameraScan(raw: String): Boolean {
            val handler = cameraHandler ?: return false
            handler(raw)
            return true
        }

        /** Lo consulta la pantalla de ajustes; no hay forma barata de saberlo si no. */
        @Volatile
        var isRunning = false
            private set

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, TallyService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, TallyService::class.java))
        }
    }
}
