package cl.icestar.pesototal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileStoreTest {

    @Test
    fun `de fabrica trae Minerva y la suma de pesos al final`() {
        val list = ProfileStore.decode("")
        assertEquals(listOf("minerva51", LabelProfile.OWN_ID), list.map { it.id })
    }

    @Test
    fun `ida y vuelta por JSON no pierde nada`() {
        val original = listOf(
            LabelProfile.minerva().copy(chip = "XYZ", decimalComma = true, template = "{codigo}", omit = "1-4, 20"),
            LabelProfile.own()
        )
        assertEquals(original, ProfileStore.decode(ProfileStore.encode(original)))
    }

    @Test
    fun `la suma de pesos siempre queda al final y nunca falta`() {
        val json = ProfileStore.encode(listOf(LabelProfile.own(), LabelProfile.minerva()))
        assertEquals(LabelProfile.OWN_ID, ProfileStore.decode(json).last().id)
        assertTrue(ProfileStore.withOwnLast(listOf(LabelProfile.minerva())).last().isOwn)
    }

    @Test
    fun `perfil guardado con 21 y serie pierde ese tramo`() {
        val viejo = """[{"id":"minerva51","nombre":"M","largo":51,"inicio":"3000",
            "plantilla":"#21{serie:20}02{articulo:014}17{vence}10{lote:20}"}]"""
        assertEquals("#02{articulo:014}17{vence}10{lote:20}", ProfileStore.decode(viejo).first().template)
        assertEquals(LabelProfile.SCREEN_DEFAULT, ProfileStore.decode(viejo).first().weightScreenText)
    }

    @Test
    fun `JSON roto vuelve a fabrica en vez de dejar la burbuja sin perfiles`() {
        assertEquals(ProfileStore.defaults(), ProfileStore.decodeOrDefaults("{roto"))
    }

    @Test
    fun `id nuevo no choca con los existentes`() {
        val list = listOf(LabelProfile.minerva().copy(id = "cliente-3"), LabelProfile.own())
        assertEquals("cliente-4", ProfileStore.newId(list))
    }
}
