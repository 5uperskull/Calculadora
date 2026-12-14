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
            id = "c", name = "C", length = 20, prefix = "77",
            article = LabelProfile.Slice(3, 6), expiry = LabelProfile.Slice(9, 8), expiryFormat = "ddMMyyyy",
            weight = LabelProfile.Slice(17, 4), weightDecimals = 1,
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
        assertTrue(ProfileEngine.problems(minerva.copy(length = 0, prefix = "")).isNotEmpty())
        assertTrue(ProfileEngine.problems(minerva.copy(omit = "1-4")).isNotEmpty())
        assertTrue(ProfileEngine.problems(minerva).isEmpty())
        assertTrue(ProfileEngine.problems(LabelProfile.own()).isEmpty())
    }
}
