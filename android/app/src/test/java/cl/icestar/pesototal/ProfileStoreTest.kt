package cl.icestar.pesototal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileStoreTest {

    @Test
    fun `de fabrica trae Minerva, Carnicos y SUMA al final`() {
        val list = ProfileStore.decode("")
        assertEquals(listOf("minerva51", "carnicos", LabelProfile.OWN_ID), list.map { it.id })
        assertEquals("SUMA", list.last().name)
    }

    @Test
    fun `ida y vuelta por JSON no pierde nada`() {
        val original = listOf(
            LabelProfile.minerva().copy(chip = "XYZ", decimalComma = true, template = "{codigo}", omit = "1-4, 20"),
            LabelProfile.carnicos().copy(
                formats = LabelProfile.carnicos().formats + LabelProfile.minerva().formats,
                variants = LabelProfile.carnicos().variants +
                    LabelProfile.Variant("V", article = LabelProfile.Affix("A", "Z"), weight = LabelProfile.Affix(suffix = " kg")),
                variant = 1
            ),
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
    fun `perfil de antes queda con un solo tipo de etiqueta`() {
        val viejo = """[{"id":"x","nombre":"Cliente X","largo":51,"inicio":"3000",
            "articulo":{"desde":19,"largo":9},"pesoDecimales":2,"plantilla":"{articulo}"}]"""
        val f = ProfileStore.decode(viejo).first().formats.single()
        assertEquals(LabelFormat(length = 51, prefix = "3000", article = LabelProfile.Slice(19, 9)), f)
    }

    @Test
    fun `variante fuera de rango queda sin variante`() {
        val json = """[{"id":"x","nombre":"X","formatos":[{"tipo":"GS1","inicio":"92"}],"variante":3}]"""
        assertEquals(-1, ProfileStore.decode(json).first().variant)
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
