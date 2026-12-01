#pragma once

#include <Arduino.h>

// ============================================================
// Mis pines según el cableado que quedó en el circuito:
// LEDs, zumbador, RFID y Bluetooth están conectados
// igual que los pines del código original de mi amigo.
// ============================================================

// LEDs de estado: verde en D2, rojo en D3
constexpr uint8_t PIN_LED_GREEN = 2;   // D2
constexpr uint8_t PIN_LED_RED   = 3;   // D3

// Zumbador en D4
constexpr uint8_t PIN_BUZZER = 4;      // D4

// Servo de la puerta en D6
constexpr uint8_t PIN_SERVO = 6;       // D6

// RFID MFRC522: RST en D9, SS/SDA en D10 (SPI: SCK=13, MOSI=11, MISO=12)
constexpr uint8_t PIN_RFID_RST = 9;    // D9
constexpr uint8_t PIN_RFID_SS  = 10;   // D10

// Bluetooth HC-05 en modo datos: RX en D7 (TXD del módulo) y
// TX en D8 por el divisor de 1k+2k hacia el RXD del módulo.
constexpr uint8_t PIN_BT_RX = 7;
constexpr uint8_t PIN_BT_TX = 8;
constexpr unsigned long BT_BAUD = 9600;

// LCD I2C por el bus hardware del Uno: SDA=A4, SCL=A5
constexpr uint8_t LCD_I2C_ADDRESS = 0x27;
constexpr unsigned long LCD_MESSAGE_TIME_MS = 2000;

// Comportamiento de la puerta: ángulos del servo y tiempo de apertura
constexpr uint8_t SERVO_LOCK_ANGLE   = 0;
constexpr uint8_t SERVO_UNLOCK_ANGLE = 90;
constexpr unsigned long UNLOCK_TIME_MS = 5000;
