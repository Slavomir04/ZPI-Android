package com.example.zpi_android.data.ble

import kotlinx.coroutines.flow.SharedFlow

/** Krótkie naciśnięcie przycisku funkcyjnego na module GIMU. */
data class DeviceButtonPress(
    /** Identyfikator modułu, na którym naciśnięto przycisk. */
    val deviceId: String,
    /** Zegar telefonu w chwili odebrania zdarzenia (µs, jak `ImuData.receptionTimestampUs`). */
    val receptionTimestampUs: Long,
)

/**
 * Zdarzenia przycisku funkcyjnego modułów GIMU – używane do wskazania prawego modułu przed pomiarem symetrii.
 *
 * Obsługa w firmware:
 * - `main.c` (format zgodny z aplikacją, pakiet 17 B) **nie wysyła** stanu przycisku;
 * - `v.1.ino` wysyła bit przycisku w bajcie flag pakietu 20 B, ale aplikacja tego formatu nie przyjmuje.
 * Zdarzenia generuje więc tylko symulator, a dla prawdziwych modułów ekran oferuje ręczne przypisanie.
 *
 * Format zdarzenia, którego oczekuje ten interfejs (nieobsługiwany przez `main.c` ani `v.1.ino`):
 * - charakterystyka `7A200003-2A1B-4C3D-8E5F-123456789ABC` (NOTIFY) w usłudze GIMU,
 * - payload 5 B, little-endian: `u8 event` (0x01 = krótkie naciśnięcie < 1 s) + `u32 timestampUs` (ten sam zegar co dane),
 * - jedno powiadomienie na naciśnięcie (z eliminacją drgań styków po stronie firmware).
 * Jeśli menedżer BLE implementuje ten interfejs, CompositeSensorManager dołącza jego zdarzenia,
 * a [supportsButton] zwraca `true`.
 */
interface IDeviceButtonEvents {
    /** Naciśnięcia przycisku na połączonych modułach. */
    val buttonPresses: SharedFlow<DeviceButtonPress>

    /** Czy dany moduł potrafi zgłosić naciśnięcie przycisku (inaczej UI proponuje przypisanie ręczne). */
    fun supportsButton(deviceId: String): Boolean
}
