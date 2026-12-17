package cl.icestar.pesototal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelProfileTest {

    private val minerva = LabelProfile.minerva()

    /** Ejemplo real validado en la especificacion de Red Carnica / Minerva. */
    private val etiqueta = "300069800701300859400100124010273804112026060000800"

    private fun ok(p: LabelProfile, code: String) =
        (ProfileEngine.identify(p, code) as ProfileEngine.Outcome.Ok).parsed

    @Test
    fun `minerva arma el codigo sin 21 ni serie`() {
        assertEquals("#02000004001001241727010310            04112026", ok(minerva, etiqueta).output)
    }

    @Test
    fun `minerva saca peso, lote y vencimiento calculado`() {
        val r = ok(minerva, etiqueta)
        assertEquals(27.38, r.kg!!, 1e-9)
        assertEquals("27.38", r.weightText)
        assertEquals("04112026", r.lot)
        // 04/11/2026 + 60 dias = 03/01/2027
        assertEquals("270103", r.expiry)
        assertEquals("400100124|04112026|270103", r.chain)
    }

    @Test
    fun `peso con coma si el WMS la pide`() {
        assertEquals("27,38", ok(minerva.copy(decimalComma = true), etiqueta).weightText)
    }

    @Test
    fun `otro largo u otro inicio no calza`() {
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(minerva, etiqueta.drop(1)))
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(minerva, "9" + etiqueta.drop(1)))
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(minerva, "#LOC0101"))
    }

    @Test
    fun `fecha de lote imposible se informa, no se adivina`() {
        val mala = etiqueta.substring(0, 34) + "45132026" + etiqueta.substring(42)
        assertTrue(ProfileEngine.identify(minerva, mala) is ProfileEngine.Outcome.Bad)
    }

    @Test
    fun `la etiqueta propia nunca la resuelve el motor`() {
        assertEquals(
            ProfileEngine.Outcome.NoMatch,
            ProfileEngine.identify(LabelProfile.own(), "921000979310301173010264430961R17261127")
        )
    }

    @Test
    fun `vencimiento escrito en la etiqueta se pasa a AAMMDD`() {
        val p = LabelProfile(
            id = "c", name = "C",
            formats = listOf(
                LabelFormat(
                    length = 20, prefix = "77",
                    article = LabelProfile.Slice(3, 6), expiry = LabelProfile.Slice(9, 8), expiryFormat = "ddMMyyyy",
                    weight = LabelProfile.Slice(17, 4), weightDecimals = 1
                )
            ),
            template = "{articulo}|{vence}|{peso}"
        )
        assertEquals("123456|261231|12.5", ok(p, "77123456311220260125").output)
    }

    @Test
    fun `omitir quita posiciones y rangos de codigo`() {
        assertEquals("EFHIJ", ProfileEngine.omitChars("ABCDEFGHIJ", "1-4, 7"))
        assertEquals("ABCDEFGHIJ", ProfileEngine.omitChars("ABCDEFGHIJ", ""))
        val p = minerva.copy(template = "{codigo}", omit = "1-18, 43-51")
        assertEquals("400100124010273804112026", ok(p, etiqueta).output)
    }

    @Test
    fun `omitir mal escrito o fuera de la etiqueta es error`() {
        assertTrue(ProfileEngine.identify(minerva.copy(template = "{codigo}", omit = "4-1"), etiqueta) is ProfileEngine.Outcome.Bad)
        assertTrue(ProfileEngine.identify(minerva.copy(template = "{codigo}", omit = "x"), etiqueta) is ProfileEngine.Outcome.Bad)
        assertTrue(ProfileEngine.identify(minerva.copy(template = "{codigo}", omit = "50-60"), etiqueta) is ProfileEngine.Outcome.Bad)
    }

    @Test
    fun `campo mas largo que la plantilla es error`() {
        assertTrue(ProfileEngine.identify(minerva.copy(template = "{lote:5}"), etiqueta) is ProfileEngine.Outcome.Bad)
    }

    @Test
    fun `perfil incompleto no se puede guardar`() {
        assertTrue(ProfileEngine.problems(minerva.copy(formats = listOf(LabelFormat()))).isNotEmpty())
        assertTrue(ProfileEngine.problems(minerva.copy(omit = "1-4")).isNotEmpty())
        assertTrue(ProfileEngine.problems(minerva).isEmpty())
        assertTrue(ProfileEngine.problems(LabelProfile.own()).isEmpty())
        assertTrue(ProfileEngine.problems(LabelProfile.carnicos()).isEmpty())
        assertTrue(ProfileEngine.problems(minerva.copy(formats = emptyList())).isNotEmpty())
    }

    // ------------------------------------------------- varios tipos y GS1

    @Test
    fun `manda el primer tipo de etiqueta que calce`() {
        val gs1 = LabelProfile.carnicos().formats.single()
        val p = minerva.copy(formats = minerva.formats + gs1, template = "{articulo}")
        assertEquals("400100124", ok(p, etiqueta).output)
        assertEquals("1000282", ok(p, "921000282310301950010262235661R17260602").output)
    }

    private val carnicos = LabelProfile.carnicos()

    @Test
    fun `carnicos GS1 sin separador usa los largos del tipo`() {
        val r = ok(carnicos, "921000282310301950010262235661R17260602")
        assertEquals("1000282", r.article)
        assertEquals("19.500", r.weightText)
        assertEquals("262235661R", r.lot)
        assertEquals("260602", r.expiry)
        assertEquals("#0200000001000282" + "10" + "          262235661R" + "17260602", r.output)
    }

    @Test
    fun `carnicos 310n pone los decimales`() {
        assertEquals("163.2", ok(carnicos, "(92)1016103(3101)001632(10)262215661R(17)260624").weightText)
        assertEquals("16.810", ok(carnicos, "(92)1016103(3103)016810(10)262215661R(17)260624").weightText)
        assertEquals("5.220", ok(carnicos, "921044400310300522010262230961R17260626").weightText)
    }

    @Test
    fun `carnicos acepta otro orden, separador GS y AI 30`() {
        val gs = ProfileEngine.GS
        val r = ok(carnicos, "921050744${gs}3103024464" + "10262010971R${gs}17260625" + "303")
        assertEquals("1050744", r.article)
        assertEquals("262010971R", r.lot)
        assertEquals("24.464", r.weightText)
        val o = ok(carnicos, "(92)1044400(10)262230961R(3102)9,690(17)260626")
        assertEquals("262230961R", o.lot)
        assertEquals("9.69", o.weightText)
        assertEquals("260626", o.expiry)
    }

    @Test
    fun `GS1 con identificador desconocido es error`() {
        assertTrue(ProfileEngine.identify(carnicos, "9210002828812345") is ProfileEngine.Outcome.Bad)
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(carnicos, "3000123"))
    }

    @Test
    fun `la variante pone prefijo y sufijo antes de rellenar`() {
        val code = "921000282310301950010262235661R17260602"
        val ac = carnicos.copy(variant = 0)
        assertEquals("#0200000001000282" + "10" + "        AC262235661R" + "17260602", ok(ac, code).output)
        val raro = carnicos.copy(
            variants = listOf(LabelProfile.Variant("X", article = LabelProfile.Affix("A", "Z"))),
            variant = 0, template = "{articulo}|{lote}"
        )
        assertEquals("A1000282Z|262235661R", ok(raro, code).output)
    }
}
