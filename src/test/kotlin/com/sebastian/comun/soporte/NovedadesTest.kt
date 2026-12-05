package com.sebastian.comun.soporte

import com.sebastian.comun.apps.Catalogo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovedadesTest {
    private val texto = """
        # Novedades de la app

        Texto de arriba que no es de ninguna versión.
        - ni esto

        ## 1.10.0 (25/11/2026)
        - Algo nuevo que
          sigue abajo.
        - [Sebastián] Solo para él.

        ## 1.9.1
        - [sebastian] Nada para la familia.

        ## 1.9.0 (21/11/2026)
        * Otra cosa.

        ## 2.0.0 (futuro)
        - Todavía no salió.
    """.trimIndent()

    @Test fun leer() {
        val familia = TextoNovedades.leer(texto, false)
        assertEquals(listOf("2.0.0", "1.10.0", "1.9.0"), familia.map { it.textoVersion })
        assertEquals(listOf("Algo nuevo que sigue abajo."), familia[1].cambios)
        assertEquals("25/11/2026", familia[1].fecha)
        val el = TextoNovedades.leer(texto, true)
        assertEquals(listOf("2.0.0", "1.10.0", "1.9.1", "1.9.0"), el.map { it.textoVersion })
        assertEquals(listOf(false, true), el[1].soloDesarrollador)
        assertEquals("Solo para él.", el[1].cambios[1])
    }

    @Test fun nuevas() {
        val todas = TextoNovedades.leer(texto, true)
        val actual = versionDe("1.10.0")
        assertEquals(listOf("1.10.0"), TextoNovedades.nuevasDesde(todas, null, actual).map { it.textoVersion })
        assertEquals(listOf("1.10.0", "1.9.1"), TextoNovedades.nuevasDesde(todas, versionDe("1.9.0"), actual).map { it.textoVersion })
        assertTrue(TextoNovedades.aMarkdown(todas.take(2).drop(1), true).contains("*(solo vos)* Solo para él."))
    }

    @Test fun versiones() {
        assertEquals(0, compararVersiones(versionDe("2.1"), versionDe("2.1.0")))
        assertTrue(compararVersiones(versionDe("2.10.0"), versionDe("2.9.9")) > 0)
        assertEquals(emptyList<Int>(), versionDe("abc"))
    }

    @Test fun catalogo() {
        val gestor = Catalogo.buscar("gestor-stock")!!
        val c = Catalogo.elegir(listOf("gestor-stock-movil-2.9.0.apk" to "a", "gestor-stock-movil-2.12.0.apk" to "b",
            "gestor-stock-2.12.0-1-x86_64.pkg.tar.zst" to "c"), gestor.archivoAndroid)!!
        assertEquals("b", c.url)
        assertNull(Catalogo.elegir(listOf("otra.apk" to "x"), gestor.archivoAndroid))
        assertTrue(Catalogo.paraInstalar("gestor-stock").none { it.oculta || it.id == "gestor-stock" })
        val gh = """{"draft":false,"assets":[{"name":"gestor-stock-movil-2.12.0.apk","browser_download_url":"https://github.com/x/y.apk"},
            {"name":"gestor-stock-movil-9.0.0.apk","browser_download_url":"http://otro.com/y.apk"}]}"""
        assertEquals(listOf("gestor-stock-movil-2.12.0.apk"), Catalogo.archivosDeGitHub(gh).map { it.first })
        val srv = """[{"nombre":"Bodrio Supremo-1.0.0.apk"},{"nombre":"sub","carpeta":true}]"""
        assertEquals("https://h/B/Bodrio%20Supremo-1.0.0.apk", Catalogo.archivosDeServidor(srv, "https://h/B/").single().second)
    }

    @Test fun limpiar() {
        assertEquals("ver https://bodrio.seb-dev.fyi/… y <correo>",
            Fallas.limpiar("ver https://bodrio.seb-dev.fyi/fallas/api?x=1 y alguien@gmail.com"))
    }
}
