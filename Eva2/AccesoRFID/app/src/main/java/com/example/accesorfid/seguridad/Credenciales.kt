package com.example.accesorfid.seguridad

import java.security.MessageDigest

// Aqui quedan las credenciales. La clave no se guarda tal cual, solo su
// huella SHA-256 con una sal delante. Lo hice asi por ISO 27400.
object Credenciales {

    // Sal delante de la clave: no es un secreto, sirve para variar la huella.
    private const val SAL = "RFID-2025-"

    // Convierte la clave en su huella SHA-256 (con sal) en hexadecimal.
    fun huella(clave: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest((SAL + clave).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // Comparo con MessageDigest.isEqual y no con ==, para que tarde siempre lo mismo.
    fun coincide(clave: String, huellaGuardada: String): Boolean {
        return MessageDigest.isEqual(
            huella(clave).toByteArray(Charsets.UTF_8),
            huellaGuardada.toByteArray(Charsets.UTF_8)
        )
    }
}
