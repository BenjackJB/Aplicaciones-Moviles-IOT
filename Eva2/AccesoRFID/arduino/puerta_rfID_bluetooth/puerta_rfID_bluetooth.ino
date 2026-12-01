/*
 * ============================================================
 *  Sistema de Control de Acceso RFID con Bluetooth
 * ============================================================
 *  Arduino UNO + MFRC522 + LCD 16x2 I2C + Servomotor SG90
 *  + modulo HC-05 + 2 LEDs + zumbador
 *
 *  Los pines de este sketch son los mismos del circuito
 *  "Arduino RFID Door Lock" del sitio Tinkered, para que el
 *  cableado que ya armes no se tenga que volver a cambiar:
 *
 *    LED verde ........... D2
 *    LED rojo ............ D3
 *    Zumbador ............ D4
 *    Servomotor .......... D6
 *    HC-05 RX (Arduino) .. D7  (recibe del TX del HC-05)
 *    HC-05 TX (Arduino) .. D8  (va al RX del HC-05 por el divisor)
 *    RC522 RST ........... D9
 *    RC522 SS (SDA) ...... D10
 *    LCD I2C ............. A4 (SDA) y A5 (SCL), direccion 0x27
 *
 *  Protocolo de mensajes (texto por linea, formato CLAVE:VALOR):
 *   Recibe desde la app:
 *     PUERTA:ABRIR     -> abre la puerta (servo a 90)
 *     PUERTA:CERRAR    -> cierra la puerta (servo a 0)
 *     ANGULO:90        -> mueve el servo a un angulo especifico
 *     LAMPARA:ON       -> enciende los dos LEDs como lampara
 *     LAMPARA:OFF      -> apaga la lampara y vuelve al estado
 *     MODO:Manual      -> cambia el modo de operacion
 *     DATO:hola        -> recibe un dato libre y lo confirma
 *     STATUS           -> consulta el estado de la puerta
 *
 *   Envia hacia la app:
 *     UID:A4964302     -> cuando se lee una tarjeta
 *     PUERTA:ABIERTA   -> cambio de estado de la puerta
 *     PUERTA:CERRADA
 *     RESULTADO:OK     -> tarjeta autorizada
 *     RESULTADO:NO     -> tarjeta no autorizada
 *     LAMPARA:ON/OFF   -> estado de la lampara
 *     MODO:...         -> modo actual confirmado
 *     DATO:...         -> eco del dato recibido
 *     UNLOCKED/LOCKED  -> respuesta al comando STATUS
 * ============================================================
 */

#include <SPI.h>
#include <MFRC522.h>
#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <Servo.h>
#include <SoftwareSerial.h>

// ------------------------------------------------------------
// Pines: los mismos del circuito de Tinkered
// ------------------------------------------------------------
#define PIN_LED_VERDE   2
#define PIN_LED_ROJO    3
#define PIN_ZUMBADOR    4
#define PIN_SERVO       6
#define PIN_BT_RX       7
#define PIN_BT_TX       8
#define PIN_RC522_RST   9
#define PIN_RC522_SS    10

// ------------------------------------------------------------
// Objetos
// ------------------------------------------------------------
MFRC522 mfrc522(PIN_RC522_SS, PIN_RC522_RST);
LiquidCrystal_I2C lcd(0x27, 16, 2);
Servo servoCerradura;
SoftwareSerial bt(PIN_BT_RX, PIN_BT_TX);

// ------------------------------------------------------------
// Constantes del sistema
// ------------------------------------------------------------
// Tarjetas autorizadas (UID de 4 bytes). Con la app conectada
// se acerca la tarjeta y el UID sale en la bitacora; si el
// suyo da distinto, se cambia por el que aparezca ahi.
const byte UID_AUTORIZADO[][4] = {
  {0xA4, 0x96, 0x43, 0x02}
};
const byte CANT_UIDS = sizeof(UID_AUTORIZADO) / sizeof(UID_AUTORIZADO[0]);

// Angulos del servo: 0 cierra y 90 abre (los del circuito)
const int ANGULO_CERRADO = 0;
const int ANGULO_ABIERTO = 90;

// La puerta se vuelve a cerrar sola despues de 5 segundos
const unsigned long TIEMPO_CIERRE_MS = 5000;

// Cuanto tiempo se queda un mensaje fijo en el LCD
const unsigned long DURACION_MENSAJE_MS = 2000;

// ------------------------------------------------------------
// Variables de estado
// ------------------------------------------------------------
bool puertaAbierta = false;
bool lamparaEncendida = false;
bool cierreProgramado = false;
unsigned long momentoApertura = 0;

String modoOperacion = "Manual";

// Junto lo que llega por Bluetooth hasta el salto de linea
String entradaBt = "";
bool descartandoLinea = false;

// El LCD vuelve al estado de la puerta solo
bool mensajeEnPantalla = false;
unsigned long momentoMensaje = 0;

// Para no leer la misma tarjeta muchas veces seguidas
unsigned long ultimaLectura = 0;

// ------------------------------------------------------------
// Setup
// ------------------------------------------------------------
void setup() {
  // Serial del monitor a 115200, igual que la guia de montaje
  Serial.begin(115200);

  // Bluetooth a 9600, la velocidad por defecto del HC-05
  bt.begin(9600);

  pinMode(PIN_LED_VERDE, OUTPUT);
  pinMode(PIN_LED_ROJO, OUTPUT);
  pinMode(PIN_ZUMBADOR, OUTPUT);
  digitalWrite(PIN_LED_VERDE, LOW);
  digitalWrite(PIN_LED_ROJO, LOW);

  // El servo arranca cerrado
  servoCerradura.attach(PIN_SERVO);
  servoCerradura.write(ANGULO_CERRADO);

  // LCD. Si no enciende, probar la direccion 0x3F en vez de 0x27
  lcd.init();
  lcd.backlight();
  mostrarMensaje("Control Acceso", "RFID + BT Listo");

  // Lector RFID
  SPI.begin();
  mfrc522.PCD_Init();

  Serial.println(F("Control de acceso RFID listo"));
}

// ------------------------------------------------------------
// Loop principal
// ------------------------------------------------------------
void loop() {
  leerBluetooth();
  leerTarjeta();
  revisarCierreAutomatico();
  revisarPantalla();
}

// ------------------------------------------------------------
// Lectura del Bluetooth (comandos desde la app)
// ------------------------------------------------------------
void leerBluetooth() {
  while (bt.available()) {
    char c = bt.read();
    if (c == '\n' || c == '\r') {
      if (!descartandoLinea && entradaBt.length() > 0) {
        procesarComando(entradaBt);
      }
      entradaBt = "";
      descartandoLinea = false;
    } else if (!descartandoLinea) {
      entradaBt += c;
      // proteccion contra lineas demasiado largas: si se pasa
      // del limite, se tira entera hasta el proximo salto de linea
      if (entradaBt.length() >= 80) {
        entradaBt = "";
        descartandoLinea = true;
      }
    }
  }
}

// ------------------------------------------------------------
// Procesa un comando con formato CLAVE:VALOR
// ------------------------------------------------------------
void procesarComando(String linea) {
  Serial.print("La app manda: ");
  Serial.println(linea);
  linea.trim();

  // STATUS no lleva dos puntos: es una consulta simple
  if (linea == "STATUS") {
    bt.println(puertaAbierta ? "UNLOCKED" : "LOCKED");
    return;
  }

  int separador = linea.indexOf(':');
  if (separador < 0) return;

  String clave = linea.substring(0, separador);
  String valor = linea.substring(separador + 1);
  clave.trim();
  valor.trim();
  clave.toUpperCase();

  if (clave == "PUERTA") {
    valor.toUpperCase();
    if (valor == "ABRIR") {
      abrirPuerta();
    } else if (valor == "CERRAR") {
      cerrarPuerta();
    }
  }
  else if (clave == "ANGULO") {
    int angulo = valor.toInt();
    if (angulo >= 0 && angulo <= 180) {
      moverAngulo(angulo);
    }
  }
  else if (clave == "LAMPARA") {
    valor.toUpperCase();
    if (valor == "ON") {
      encenderLampara();
    } else if (valor == "OFF") {
      apagarLampara();
    }
  }
  else if (clave == "MODO") {
    modoOperacion = valor;
    bt.print("MODO:");
    bt.println(modoOperacion);
    mostrarMensaje("Modo:", modoOperacion);
  }
  else if (clave == "DATO") {
    bt.print("DATO:");
    bt.println(valor);
    mostrarMensaje("Dato recibido", valor);
  }
}

// ------------------------------------------------------------
// Acciones de la puerta y la lampara
// ------------------------------------------------------------
void abrirPuerta() {
  servoCerradura.write(ANGULO_ABIERTO);
  puertaAbierta = true;
  cierreProgramado = true;
  momentoApertura = millis();
  pintarLuces();
  mostrarEstadoPuerta();
  bt.println("PUERTA:ABIERTA");
}

void cerrarPuerta() {
  servoCerradura.write(ANGULO_CERRADO);
  puertaAbierta = false;
  cierreProgramado = false;
  pintarLuces();
  mostrarEstadoPuerta();
  bt.println("PUERTA:CERRADA");
}

void moverAngulo(int angulo) {
  servoCerradura.write(angulo);
  puertaAbierta = (angulo >= 45);
  // el angulo lo maneja la app directo, asi que aca no se
  // programa el cierre automatico
  cierreProgramado = false;
  pintarLuces();
  mostrarAngulo(angulo);
  bt.println(puertaAbierta ? "PUERTA:ABIERTA" : "PUERTA:CERRADA");
}

void encenderLampara() {
  lamparaEncendida = true;
  pintarLuces();
  bt.println("LAMPARA:ON");
}

void apagarLampara() {
  lamparaEncendida = false;
  pintarLuces();
  bt.println("LAMPARA:OFF");
}

// Este circuito no tiene un foco aparte para la lampara de la
// app, asi que se usan los dos LEDs encendidos a la vez. Cuando
// la lampara esta apaga, los LEDs vuelven a mostrar el estado
// de la puerta (verde = abierta, rojo = cerrada).
void pintarLuces() {
  if (lamparaEncendida) {
    digitalWrite(PIN_LED_VERDE, HIGH);
    digitalWrite(PIN_LED_ROJO, HIGH);
  } else if (puertaAbierta) {
    digitalWrite(PIN_LED_VERDE, HIGH);
    digitalWrite(PIN_LED_ROJO, LOW);
  } else {
    digitalWrite(PIN_LED_VERDE, LOW);
    digitalWrite(PIN_LED_ROJO, HIGH);
  }
}

// ------------------------------------------------------------
// Cierre automatico de la puerta
// ------------------------------------------------------------
void revisarCierreAutomatico() {
  if (cierreProgramado && millis() - momentoApertura >= TIEMPO_CIERRE_MS) {
    cerrarPuerta();
  }
}

// ------------------------------------------------------------
// Lectura de tarjeta RFID
// ------------------------------------------------------------
void leerTarjeta() {
  // Espera a que haya una tarjeta cerca
  if (!mfrc522.PICC_IsNewCardPresent()) return;
  if (!mfrc522.PICC_ReadCardSerial()) return;

  // Evita leer la misma tarjeta cada 2 segundos
  if (millis() - ultimaLectura < 2000) return;
  ultimaLectura = millis();

  // Arma el UID en hexadecimal sin espacios: A4964302
  String uid = "";
  for (byte i = 0; i < mfrc522.uid.size; i++) {
    if (mfrc522.uid.uidByte[i] < 0x10) uid += "0";
    uid += String(mfrc522.uid.uidByte[i], HEX);
  }
  uid.toUpperCase();

  // Envia el UID leido hacia la aplicacion
  Serial.print("UID:");
  Serial.println(uid);
  bt.print("UID:");
  bt.println(uid);

  if (tarjetaAutorizada(mfrc522.uid.uidByte, mfrc522.uid.size)) {
    bt.println("RESULTADO:OK");
    abrirPuerta();
    mostrarMensaje("Acceso concedido", "Puerta abierta");
    tonoAcierto();
  } else {
    bt.println("RESULTADO:NO");
    mostrarMensaje("Acceso denegado", "Tarjeta invalida");
    tonoError();
  }

  mfrc522.PICC_HaltA();
  mfrc522.PCD_StopCrypto1();
}

// Compara el UID leido con los de la lista de autorizados
bool tarjetaAutorizada(const byte *uid, byte tamano) {
  // las tarjetas de este proyecto traen UID de 4 bytes
  if (tamano != 4) return false;

  for (byte n = 0; n < CANT_UIDS; n++) {
    bool igual = true;
    for (byte j = 0; j < 4; j++) {
      if (UID_AUTORIZADO[n][j] != uid[j]) {
        igual = false;
        break;
      }
    }
    if (igual) return true;
  }
  return false;
}

// ------------------------------------------------------------
// Sonidos del zumbador
// ------------------------------------------------------------
void tonoAcierto() {
  tone(PIN_ZUMBADOR, 1200, 120);
  delay(140);
  tone(PIN_ZUMBADOR, 1700, 140);
  delay(170);
  noTone(PIN_ZUMBADOR);
}

void tonoError() {
  tone(PIN_ZUMBADOR, 300, 220);
  delay(260);
  tone(PIN_ZUMBADOR, 220, 260);
  delay(300);
  noTone(PIN_ZUMBADOR);
}

// ------------------------------------------------------------
// Pantalla LCD
// ------------------------------------------------------------
void mostrarEstadoPuerta() {
  mensajeEnPantalla = false;
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print("Puerta:");
  lcd.setCursor(0, 1);
  lcd.print(puertaAbierta ? "ABIERTA" : "CERRADA");
}

// Muestra un mensaje por 2 segundos y despues vuelve el estado
void mostrarMensaje(String fila1, String fila2) {
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print(fila1.substring(0, 16));
  lcd.setCursor(0, 1);
  lcd.print(fila2.substring(0, 16));
  mensajeEnPantalla = true;
  momentoMensaje = millis();
}

void mostrarAngulo(int angulo) {
  mostrarMensaje("Servo:", String(angulo) + " grados");
}

// Cuando se acaba el tiempo del mensaje, vuelve el estado
void revisarPantalla() {
  if (mensajeEnPantalla && millis() - momentoMensaje >= DURACION_MENSAJE_MS) {
    mostrarEstadoPuerta();
  }
}
