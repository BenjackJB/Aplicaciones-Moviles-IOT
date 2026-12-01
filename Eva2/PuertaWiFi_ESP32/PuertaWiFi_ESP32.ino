/*
 * ============================================================
 *  PUENTE WIFI - ESP32  (sistema hibrido) - VERSION ACTUALIZADA
 * ============================================================
 *  En el sistema hibrido, el Arduino sigue mandando en la puerta
 *  (RFID, LCD, servo, LEDs, zumbador y Bluetooth) y yo solo
 *  agrego el WiFi. No toco ningun cable de la puerta.
 *
 *  Me comunico con el Arduino por el monitor serie:
 *   - GPIO16 (RX) recibe el estado desde el Arduino D1,
 *     a traves de un divisor de tension de 1k + 2k
 *     (porque el Arduino habla a 5V y yo soy de 3.3V)
 *   - GPIO17 (TX) manda las ordenes al Arduino D0, directo
 *     (mis 3.3V le alcanzan al Arduino para leerlas)
 *
 *  Red WiFi propia: "PuertaWiFi" -> http://192.168.4.1
 *
 *  Lo que expone por HTTP (lo usa la app AccesoRFID y la web):
 *    GET /                  -> pagina web con el estado de la puerta
 *    GET /open              -> manda OPEN al Arduino (botón web)
 *    GET /close             -> manda CLOSE al Arduino (boton web)
 *    GET /consola           -> lineas nuevas que mando el Arduino
 *    GET /consola?desde=N   -> solo las de numero mayor que N
 *    GET /enviar?c=COMANDO  -> manda un comando CLAVE:VALOR
 *
 *  La app prueba /consola al conectar: si contesta, tengo el
 *  firmware completo (llegan UID, estado y bitacora); si contesta
 *  404, soy el codigo viejo y la app se queda en modo basico
 *  (abrir, cerrar y estado leyendo la pagina).
 * ============================================================
 */

#include <WiFi.h>
#include <WebServer.h>

#define PIN_RX 16            // desde el Arduino D1 (por el divisor)
#define PIN_TX 17            // hacia el Arduino D0
#define VELOCIDAD 115200     // igual que el monitor serie del Arduino

WebServer server(80);

bool puertaAbierta = false;
bool estadoRecibido = false;
unsigned long ultimaConsulta = 0;

// ------------------------------------------------------------
// Memoria de las lineas que manda el Arduino: las guardo con un
// numero correlativo para que la app pueda pedir "dame las que
// son mayores que la ultima que vi". Si se llena, se va la mas
// vieja (como un buffer circular chiquito).
// ------------------------------------------------------------
const int CAPACIDAD_BUFFER = 40;
String bufferLineas[CAPACIDAD_BUFFER];
long bufferNumeros[CAPACIDAD_BUFFER];
int cantidadBuffer = 0;
long siguienteNumero = 1;   // numero que tendra la proxima linea

void guardarLinea(const String &linea) {
  if (linea.length() == 0) return;

  if (cantidadBuffer >= CAPACIDAD_BUFFER) {
    // Se lleno: corro todas una posicion para liberar la ultima
    for (int i = 1; i < CAPACIDAD_BUFFER; i++) {
      bufferLineas[i - 1] = bufferLineas[i];
      bufferNumeros[i - 1] = bufferNumeros[i];
    }
    cantidadBuffer--;
  }

  bufferLineas[cantidadBuffer] = linea;
  bufferNumeros[cantidadBuffer] = siguienteNumero;
  siguienteNumero++;
  cantidadBuffer++;
}

// ------------------------------------------------------------
// Cada 2 segundos le pido al Arduino que me diga el estado
// ------------------------------------------------------------
void consultarEstado() {
  if (millis() - ultimaConsulta >= 2000) {
    ultimaConsulta = millis();
    Serial2.println(F("STATUS"));
  }
}

// ------------------------------------------------------------
// Leo lo que manda el Arduino. Las lineas STATE:... son solo
// para mi pagina web; todo lo demas (UID, RESULTADO, PUERTA:...)
// se guarda para que la app lo pida por /consola.
// ------------------------------------------------------------
void leerEstado() {
  while (Serial2.available()) {
    String linea = Serial2.readStringUntil('\n');
    linea.trim();
    if (linea == "STATE:OPEN") {
      puertaAbierta = true;
      estadoRecibido = true;
    } else if (linea == "STATE:CLOSED") {
      puertaAbierta = false;
      estadoRecibido = true;
    } else if (linea.length() > 0) {
      guardarLinea(linea);
    }
  }
}

// ------------------------------------------------------------
// Mi pagina web: muestro el estado real de la puerta y los
// botones para abrir o cerrar desde el celular
// ------------------------------------------------------------
void handleRoot() {
  String html =
    "<!DOCTYPE html><html><head><meta charset='utf-8'>"
    "<meta name='viewport' content='width=device-width,initial-scale=1'>"
    "<title>Puerta WiFi</title><style>"
    "body{background:#111;color:#eee;font-family:sans-serif;text-align:center;padding:24px}"
    "h1{color:#4caf50;font-size:1.6em}"
    ".estado{font-size:1.3em;margin:16px 0;padding:16px;background:#1e1e1e;border-radius:10px}"
    ".abierto{color:#ffb300}.cerrado{color:#66bb6a}.espera{color:#888}"
    ".btn{display:inline-block;margin:8px;padding:16px 28px;font-size:1.1em;"
    "border:none;border-radius:10px;color:#fff;text-decoration:none;font-weight:bold}"
    ".abrir{background:#2e7d32}.cerrar{background:#c62828}"
    ".pie{color:#777;font-size:.85em;margin-top:18px}"
    "</style></head><body>"
    "<h1>Puerta RFID - Hibrido</h1>"
    "<div class='estado'>";
  if (!estadoRecibido) {
    html += "<span class='espera'>Conectando con el Arduino...</span>";
  } else if (puertaAbierta) {
    html += "<span class='abierto'>PUERTA ABIERTA</span>";
  } else {
    html += "<span class='cerrado'>PUERTA CERRADA</span>";
  }
  html +=
    "</div>"
    "<a class='btn abrir' href='/open'>ABRIR</a>"
    "<a class='btn cerrar' href='/close'>CERRAR</a>"
    "<div class='pie'>Red WiFi: PuertaWiFi | Bluetooth: HC-05 (la app)</div>"
    "</body></html>";
  server.send(200, "text/html", html);
}

// ------------------------------------------------------------
// Cuando tocan ABRIR o CERRAR, mando la orden al Arduino
// y vuelvo a la pagina (asi no se reabre por error)
// ------------------------------------------------------------
void handleOpen() {
  Serial2.println(F("OPEN"));
  server.sendHeader("Location", "/");
  server.send(303);
}

void handleClose() {
  Serial2.println(F("CLOSE"));
  server.sendHeader("Location", "/");
  server.send(303);
}

// ------------------------------------------------------------
// La app me pide las lineas nuevas del Arduino. Si no manda
// "desde", solo le aviso cual es el ultimo numero para que
// arrance de ahi y no le lleguen lineas viejas.
// Cada linea sale con su numero delante: 12:UID:A4964302
// ------------------------------------------------------------
void handleConsola() {
  long desde = siguienteNumero - 1;
  if (server.hasArg("desde")) {
    desde = server.arg("desde").toInt();
  }

  String salida = "";
  for (int i = 0; i < cantidadBuffer; i++) {
    if (bufferNumeros[i] > desde) {
      salida += String(bufferNumeros[i]);
      salida += ":";
      salida += bufferLineas[i];
      salida += "\n";
    }
  }
  salida += "SIGUIENTE:";
  salida += String(siguienteNumero);
  salida += "\n";

  server.send(200, "text/plain", salida);
}

// ------------------------------------------------------------
// La app me manda un comando (por ejemplo PUERTA:ABRIR) y se lo
// reenvio al Arduino tal cual, igual que lo haria por Bluetooth.
// ------------------------------------------------------------
void handleEnviar() {
  if (!server.hasArg("c")) {
    server.send(400, "text/plain", "FALTA_COMANDO");
    return;
  }

  String comando = server.arg("c");
  comando.trim();
  if (comando.length() == 0 || comando.length() > 80) {
    server.send(400, "text/plain", "COMANDO_INVALIDO");
    return;
  }

  Serial2.println(comando);
  server.send(200, "text/plain", "OK");
}

// ------------------------------------------------------------
// Arranque: serial con el Arduino, WiFi propio y servidor web
// ------------------------------------------------------------
void setup() {
  Serial.begin(115200);   // depuracion por el USB del ESP32
  Serial2.begin(VELOCIDAD, SERIAL_8N1, PIN_RX, PIN_TX);

  // Punto de acceso propio: no necesita router ni internet
  WiFi.mode(WIFI_AP);
  WiFi.softAP("PuertaWiFi");   // red abierta, sin clave

  server.on("/", handleRoot);
  server.on("/open", HTTP_GET, handleOpen);
  server.on("/close", HTTP_GET, handleClose);
  server.on("/consola", HTTP_GET, handleConsola);
  server.on("/enviar", HTTP_GET, handleEnviar);
  server.begin();

  Serial.println(F("Puente WiFi listo"));
  Serial.println(F("Red: PuertaWiFi -> http://192.168.4.1"));
  Serial.println(F("Endpoints: /open /close /consola /enviar"));
}

// ------------------------------------------------------------
// Loop: consulto el estado, leo las respuestas y atiendo la web
// ------------------------------------------------------------
void loop() {
  consultarEstado();
  leerEstado();
  server.handleClient();
}
