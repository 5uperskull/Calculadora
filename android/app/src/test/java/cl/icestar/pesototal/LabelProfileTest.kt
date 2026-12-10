package cl.icestar.pesototal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelProfileTest {

    private val minerva = LabelProfile.minerva()

    /** Ejemplo real validado en la especificacion de Red Carnica / Minerva. */
    private val etiqueta = "300069800701300859400100124010273804112026060000800"

    private fun ok(profiles: List<LabelProfile>, code: String) =
        (ProfileEngine.identify(profiles, code) as ProfileEngine.Outcome.Ok).parsed

    @Test
    fun `minerva arma el codigo EAN-128 exacto de la especificacion`() {
        val r = ok(listOf(minerva), etiqueta)
        assertEquals(
            "#21  30006980070130085902000004001001241727010310            04112026",
            r.output
        )
    }

    @Test
    fun `minerva saca peso, lote y vencimiento calculado`() {
        val r = ok(listOf(minerva), etiqueta)
        assertEquals(27.38, r.kg!!, 1e-9)
        assertEquals("27.38", r.weightText)
        assertEquals("04112026", r.lot)
        // 04/11/2026 + 60 dias = 03/01/2027
        assertEquals("270103", r.expiry)
        assertEquals("400100124|04112026|270103", r.chain)
    }

    @Test
    fun `peso con coma si el WMS la pide`() {
        val r = ok(listOf(minerva.copy(decimalComma = true)), etiqueta)
        assertEquals("27,38", r.weightText)
    }

    @Test
    fun `otro largo u otro inicio no calza con ningun perfil`() {
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(listOf(minerva), etiqueta.drop(1)))
        assertEquals(
            ProfileEngine.Outcome.NoMatch,
            ProfileEngine.identify(listOf(minerva), "9" + etiqueta.drop(1))
        )
        assertEquals(ProfileEngine.Outcome.NoMatch, ProfileEngine.identify(listOf(minerva), "#LOC0101"))
    }

    @Test
    fun `perfil apagado no calza`() {
        assertEquals(
            ProfileEngine.Outcome.NoMatch,
            ProfileEngine.identify(listOf(minerva.copy(enabled = false)), etiqueta)
        )
    }

    @Test
    fun `fecha de lote imposible se informa, no se adivina`() {
        val mala = etiqueta.substring(0, 34) + "45132026" + etiqueta.substring(42)
        val outcome = ProfileEngine.identify(listOf(minerva), mala)
        assertTrue(outcome is ProfileEngine.Outcome.Bad)
    }

    @Test
    fun `el primero que calza manda`() {
        val generico = minerva.copy(id = "x", name = "Genérico", prefix = "", template = "{codigo}")
        assertEquals("Genérico", ok(listOf(generico, minerva), etiqueta).profile.name)
        assertEquals(minerva.name, ok(listOf(minerva, generico), etiqueta).profile.name)
    }

    @Test
    fun `la etiqueta propia nunca la resuelve el motor`() {
        assertEquals(
            ProfileEngine.Outcome.NoMatch,
            ProfileEngine.identify(listOf(LabelProfile.own()), "921000979310301173010264430961R17261127")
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
        val r = ok(listOf(p), "77123456311220260125")
        assertEquals("123456|261231|12.5", r.output)
    }

    @Test
    fun `campo mas largo que la plantilla es error`() {
        val p = minerva.copy(template = "{serie:10}")
        assertTrue(ProfileEngine.identify(listOf(p), etiqueta) is ProfileEngine.Outcome.Bad)
    }

    @Test
    fun `perfil sin largo ni inicio no se puede guardar`() {
        assertTrue(ProfileEngine.problems(minerva.copy(length = 0, prefix = "")).isNotEmpty())
        assertTrue(ProfileEngine.problems(minerva).isEmpty())
        assertTrue(ProfileEngine.problems(LabelProfile.own()).isEmpty())
    }
}
