package com.example.listadecompras

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    // Lista mutable para almacenar los productos
    private val listaCompras = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val input = findViewById<EditText>(R.id.editProducto)
        val btnAgregar = findViewById<Button>(R.id.btnAgregar)
        val txtLista = findViewById<TextView>(R.id.txtLista)

        btnAgregar.setOnClickListener {
            val producto = input.text.toString()

            // Validar que no esté vacío (null safety)
            if (producto.isNotEmpty()) {
                listaCompras.add(producto)
                txtLista.text = listaCompras.joinToString("\n")
                input.text.clear()
            } else {
                txtLista.text = "Ingrese un producto válido"
            }
        }
    }
}
