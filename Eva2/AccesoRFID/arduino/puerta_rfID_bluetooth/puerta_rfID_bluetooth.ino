/*
 * ============================================================
 *  Sistema de Control de Acceso RFID con Bluetooth
 * ============================================================
 *  Arduino UNO + MFRC522 + LCD 16x2 I2C + Servomotor SG90 + HC-05
 *
 *  Este sketch corrige los problemas que tuvo la version anterior:
 *   1. LCD sin funcionamiento: ahora se usa LiquidCrystal_I2C
 *      con la direccion correcta 0x27 y se enciende el backlight
 *      explicitamente con lcd.backlight() (sin esto la pantalla
 *      queda apagada aunque el modulo este bien conectado).
 *   2. Sin configuracion de Bluetooth: se agrega el modulo HC-05
 *      por SoftwareSerial. El Arduino ahora recibe comandos desde
 *      la aplicacion Android y envia los eventos de acceso.
 *
 *  Protocolo de mensajes (texto por linea, formato CLAVE:VALOR):
 *   Recibe desde la app:
 *     PUERTA:ABRIR     -> abre la puerta (servo a 70)
 *     PUERTA:CERRAR    -> cierra la puerta (servo a 160)
 *     ANGULO:90        -> mueve el servo a un angulo especifico
 *     LAMPARA:ON       -> enciende la lampara (pin 4)
 *     LAMPARA:OFF      -> apaga la lampara
 *     MODO:Manual      -> cambia el modo de operacion
 *     DATO:hola        -> recibe un dato libre y lo confirma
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
 * ============================================================
 */

#include <SPI.h>
#include <MFRC522.h>
#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <Servo.h>
#include <SoftwareSerial.h>

// ------------------------------------------------------------
// Pines
// ------------------------------------------------------------
// MFRC522 (SPI): SS=10, MOSI=11, MISO=12, SCK=13, RST=9
#define PIN_RC522_SS   10
#define PIN_RC522_RST  9

// Servomotor de la cerradura
#define PIN_SERVO      5

// Lampara de la puerta (LED)
#define PIN_LAMPARA    4

// HC-05 por SoftwareSerial: RX=2 (del Arduino), TX=3 (al Arduino)
#define PIN_BT_RX      2
#define PIN_BT_TX      3

// ------------------------------------------------------------
// Objetos
// ------------------------------------------------------------
MFRC522 mfrc522(PIN_RC522_SS, PIN_RC522_RST);

// Direccion I2C del LCD 16x2. La mayoria de los modulos con
// el chip PCF8574 tienen 0x27. Si no enciende, probar 0x3F.
LiquidCrystal_I2C lcd(0x27, 16, 2);

Servo servoCerradura;

// RX del Bluetooth recibe lo que manda el celular (TX del HC-05)
SoftwareSerial bt(PIN_BT_RX, PIN_BT_TX); // RX, TX

// ------------------------------------------------------------
// Constantes del sistema
// ------------------------------------------------------------
// UID de la tarjeta autorizada (misma del proyecto anterior)
const byte UID_AUTORIZADO[4] = {0xA4, 0x96, 0x43, 0x02};

// Angulos del servo para abrir y cerrar
const int ANGULO_ABIERTO  = 70;
const int ANGULO_CERRADO  = 160;

// ------------------------------------------------------------
// Variables de estado
// ------------------------------------------------------------
bool puertaAbierta   = false;
bool lamparaEncendida = false;
String modoOperacion  = "Manual";

// Buffer para ir juntando lo que llega por Bluetooth hasta
// encontrar el salto de linea
String entradaBt = "";

// Tiempo de la ultima lectura de tarjeta (para no leer la
// misma tarjeta muchas veces seguidas)
unsigned long ultimaLectura = 0;

// ------------------------------------------------------------
// Setup
// ------------------------------------------------------------
void setup() {
  // Serial del monitor (solo para depuracion)
  Serial.begin(9600);

  // Bluetooth a 9600 (velocidad por defecto del HC-05 en modo dato)
  bt.begin(9600);

  // Lampara
  pinMode(PIN_LAMPARA, OUTPUT);
  digitalWrite(PIN_LAMPARA, LOW);

  // Servomotor: arranca cerrado
  servoCerradura.attach(PIN_SERVO);
  servoCerradura.write(ANGULO_CERRADO);

  // LCD I2C
  // init() inicializa el modulo pero NO enciende la luz de
  // fondo. Sin la linea siguiente la pantalla se ve muerta,
  // que era justamente el problema de la version anterior.
  lcd.init();
  lcd.backlight();
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print("Control Acceso");
  lcd.setCursor(0, 1);
  lcd.print("RFID + BT Listo");

  // SPI y MFRC522
  SPI.begin();
  mfrc522.PCD_Init();

  // Mensaje de bienvenida por Bluetooth hacia la app
  bt.println("MODO:Manual");
  bt.println("PUERTA:CERRADA");
  bt.println("LAMPARA:OFF");

  delay(2000);
  mostrarEstadoPuerta();
}

// ------------------------------------------------------------
// Loop principal
// ------------------------------------------------------------
void loop() {
  leerBluetooth();
  leerTarjeta();
}

// ------------------------------------------------------------
// Lectura del Bluetooth (comandos desde la app)
// ------------------------------------------------------------
void leerBluetooth() {
  while (bt.available()) {
    char c = bt.read();
    if (c == '\n' || c == '\r') {
      if (entradaBt.length() > 0) {
        procesarComando(entradaBt);
        entradaBt = "";
      }
    } else {
      entradaBt += c;
      // proteccion contra lineas demasiado largas
      if (entradaBt.length() > 60) {
        entradaBt = "";
      }
    }
  }
}

// ------------------------------------------------------------
// Procesa un comando con formato CLAVE:VALOR
// ------------------------------------------------------------
void procesarComando(String linea) {
  Serial.print("BT recibe: ");
  Serial.println(linea);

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
      servoCerradura.write(angulo);
      puertaAbierta = (angulo == ANGULO_ABIERTO);
      bt.print("PUERTA:");
      bt.println(puertaAbierta ? "ABIERTA" : "CERRADA");
      mostrarAngulo(angulo);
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
    lcd.clear();
    lcd.setCursor(0, 0);
    lcd.print("Modo:");
    lcd.setCursor(0, 1);
    lcd.print(modoOperacion);
    delay(1500);
    mostrarEstadoPuerta();
  }
  else if (clave == "DATO") {
    bt.print("DATO:");
    bt.println(valor);
    lcd.clear();
    lcd.setCursor(0, 0);
    lcd.print("Dato recibido");
    lcd.setCursor(0, 1);
    lcd.print(valor.substring(0, 16));
    delay(1500);
    mostrarEstadoPuerta();
  }
}

// ------------------------------------------------------------
// Acciones de la puerta y la lampara
// ------------------------------------------------------------
void abrirPuerta() {
  servoCerradura.write(ANGULO_ABIERTO);
  puertaAbierta = true;
  bt.println("PUERTA:ABIERTA");
  mostrarEstadoPuerta();
}

void cerrarPuerta() {
  servoCerradura.write(ANGULO_CERRADO);
  puertaAbierta = false;
  bt.println("PUERTA:CERRADA");
  mostrarEstadoPuerta();
}

void encenderLampara() {
  digitalWrite(PIN_LAMPARA, HIGH);
  lamparaEncendida = true;
  bt.println("LAMPARA:ON");
}

void apagarLampara() {
  digitalWrite(PIN_LAMPARA, LOW);
  lamparaEncendida = false;
  bt.println("LAMPARA:OFF");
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
  bt.print("UID:");
  bt.println(uid);

  // Valida contra la tarjeta autorizada
  bool autorizada = true;
  for (byte i = 0; i < mfrc522.uid.size; i++) {
    if (mfrc522.uid.uidByte[i] != UID_AUTORIZADO[i]) {
      autorizada = false;
      break;
    }
  }

  // Muestra el resultado en el LCD y lo envia a la app
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print("UID:");
  lcd.print(uid.substring(0, 12));

  if (autorizada) {
    bt.println("RESULTADO:OK");
    abrirPuerta();
    lcd.setCursor(0, 1);
    lcd.print("Acceso concedido");
    delay(3000);
    cerrarPuerta();
  } else {
    bt.println("RESULTADO:NO");
    lcd.setCursor(0, 1);
    lcd.print("Tarjeta no autorizada");
    delay(2000);
    mostrarEstadoPuerta();
  }

  mfrc522.PICC_HaltA();
  mfrc522.PCD_StopCrypto1();
}

// ------------------------------------------------------------
// Pantalla LCD
// ------------------------------------------------------------
void mostrarEstadoPuerta() {
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print("Puerta:");
  lcd.setCursor(0, 1);
  lcd.print(puertaAbierta ? "ABIERTA" : "CERRADA");
}

void mostrarAngulo(int angulo) {
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print("Servo:");
  lcd.setCursor(0, 1);
  lcd.print(angulo);
  lcd.print(" grados");
}
