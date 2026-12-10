package cl.icestar.pesototal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileStoreTest {

    @Test
    fun `de fabrica trae Minerva y la etiqueta propia al final`() {
        val list = ProfileStore.decode("")
        assertEquals(listOf("minerva51", LabelProfile.OWN_ID), list.map { it.id })
    }

    @Test
    fun `ida y vuelta por JSON no pierde nada`() {
        val original = listOf(LabelProfile.minerva().copy(decimalComma = true), LabelProfile.own(false))
        assertEquals(original, ProfileStore.decode(ProfileStore.encode(original)))
    }

    @Test
    fun `la etiqueta propia siempre queda al final y nunca falta`() {
        val json = ProfileStore.encode(listOf(LabelProfile.own(), LabelProfile.minerva()))
        assertEquals(LabelProfile.OWN_ID, ProfileStore.decode(json).last().id)
        val sinPropia = ProfileStore.withOwnLast(listOf(LabelProfile.minerva()))
        assertTrue(sinPropia.last().isOwn)
    }

    @Test
    fun `apagar la etiqueta propia se recuerda`() {
        val json = ProfileStore.encode(listOf(LabelProfile.own(enabled = false)))
        assertFalse(ProfileStore.decode(json).last().enabled)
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
