# Module gimu-android

Aplikacja mobilna systemu GIMU do prowadzenia treningu siłowego z modułami pomiarowymi IMU łączonymi przez
Bluetooth Low Energy. Obejmuje szablony ćwiczeń, trening z podglądem na żywo (powtórzenia, dynamika ruchu,
pauzy, symetria lewej i prawej strony), podsumowania z ręczną korektą wyników, historię i statystyki.
Dane są synchronizowane przez PowerSync z bazą Supabase. W buildzie deweloperskim dostępne są symulowane
moduły i generator przykładowej historii – wyniki z nich są zawsze oznaczone jako symulacja.

# Package com.example.zpi_android

Punkt wejścia aplikacji: klasa `Application` z Hilt i główna aktywność.

# Package com.example.zpi_android.data

Wspólne struktury danych warstwy danych, m.in. pojedyncza próbka IMU odebrana z modułu.

# Package com.example.zpi_android.data.ble

Komunikacja z modułami GIMU: połączenie prawdziwego BLE z symulatorem w jedno źródło, stan Bluetooth
i uprawnień, ustawianie częstotliwości nadawania oraz zdarzenia przycisku funkcyjnego modułu.

# Package com.example.zpi_android.data.exercise

Źródło historii treningów dla UI: łączy ćwiczenia z bazy, wyniki z bieżącego uruchomienia aplikacji
i treningi z generatora danych testowych.

# Package com.example.zpi_android.data.notification

Sygnały dźwiękowe odtwarzane w trakcie treningu.

# Package com.example.zpi_android.data.powersync

Sesja PowerSync, schemat lokalnej bazy i połączenie z backendem Supabase.

# Package com.example.zpi_android.data.powersync.auth

Logowanie i rejestracja przez Supabase Auth oraz mapowanie stanu sesji i błędów na model domeny.

# Package com.example.zpi_android.data.powersync.device

Repozytorium modułów pomiarowych zapisanych w bazie.

# Package com.example.zpi_android.data.powersync.device.queries

Zapytania SQL do tabeli modułów pomiarowych.

# Package com.example.zpi_android.data.powersync.entity

Definicje tabel lokalnej bazy PowerSync i odczyt ich wierszy.

# Package com.example.zpi_android.data.powersync.exercise

Repozytoria szablonów ćwiczeń i wykonanych ćwiczeń oraz kodowanie danych do formatu JSON zapisywanego w bazie.

# Package com.example.zpi_android.data.powersync.exercise.queries

Zapytania SQL do tabel szablonów, ćwiczeń i surowych próbek.

# Package com.example.zpi_android.data.powersync.sync

Stan synchronizacji lokalnej bazy z serwerem.

# Package com.example.zpi_android.data.simulation

Symulowane moduły GIMU (deterministyczny generator ruchu z profilami) i generator przykładowej historii
treningów – dostępne tylko w buildzie deweloperskim.

# Package com.example.zpi_android.di

Moduły Hilt wiążące interfejsy domeny z implementacjami warstwy danych.

# Package com.example.zpi_android.domain.auth

Model użytkownika i sesji oraz kontrakt repozytorium uwierzytelniania.

# Package com.example.zpi_android.domain.device

Model modułu pomiarowego i kontrakt jego repozytorium.

# Package com.example.zpi_android.domain.exercise

Model szablonów ćwiczeń, wykonanych ćwiczeń i ich wyników (serie, powtórzenia, pauzy, symetria, korekty)
wraz z kontraktami repozytoriów.

# Package com.example.zpi_android.domain.module

Infrastruktura modułów analizy: kontrakt modułu przetwarzającego strumień próbek i serwis, który je uruchamia.

# Package com.example.zpi_android.domain.module.movement

Bazowe moduły analizy ruchu: licznik powtórzeń, dynamika ruchu, detektor pauz, dynamika osobno dla stron
i uproszczony przebieg przyspieszenia do wykresów.

# Package com.example.zpi_android.domain.module.symmetry

Kontrakt modułu symetrii lewej i prawej strony oraz testowy moduł symetrii.

# Package com.example.zpi_android.domain.module.timing

Wyrównanie zegarów kilku modułów do wspólnej osi czasu telefonu.

# Package com.example.zpi_android.domain.notification

Kontrakt powiadomień dźwiękowych.

# Package com.example.zpi_android.domain.sync

Model stanu synchronizacji i kontrakt jego repozytorium.

# Package com.example.zpi_android.ui.auth

Ekrany logowania i rejestracji.

# Package com.example.zpi_android.ui.common

Nawigacja aplikacji: trasy, menu boczne i graf ekranów sterowany stanem sesji.

# Package com.example.zpi_android.ui.common.charts

Wykresy liniowe i słupkowe (biblioteka Vico) oraz matematyka osi.

# Package com.example.zpi_android.ui.common.components

Wspólne komponenty Compose: panele, nagłówki, ikony i elementy ekranów-list.

# Package com.example.zpi_android.ui.deviceconnection

Ekran urządzeń: skanowanie, łączenie modułów, diagnostyka strumienia i panel symulacji.

# Package com.example.zpi_android.ui.exercise

Lista szablonów ćwiczeń z wyszukiwaniem oraz wspólne funkcje formatujące dane ćwiczeń.

# Package com.example.zpi_android.ui.exercise.editor

Edytor szablonu ćwiczenia: serie, mierzone parametry i przypisane moduły.

# Package com.example.zpi_android.ui.exercise.session

Ekran treningu: kolejne serie z podglądem na żywo i podsumowaniem po każdej serii.

# Package com.example.zpi_android.ui.exercise.setup

Przygotowanie ćwiczenia z pomiarem symetrii: dwa aktywne moduły, instrukcja montażu i wskazanie stron.

# Package com.example.zpi_android.ui.exercise.summary

Podsumowanie wykonanego ćwiczenia i szczegóły serii z ręczną korektą wyników.

# Package com.example.zpi_android.ui.history

Historia treningów z wyszukiwaniem, pogrupowana po dniach.

# Package com.example.zpi_android.ui.mainscreen

Ekran Start: tydzień w liczbach, ostatni trening, szybki start i stan modułów.

# Package com.example.zpi_android.ui.statistics

Statystyki: przegląd zakresu w tygodniach i postęp wybranego szablonu.

# Package com.example.zpi_android.ui.theme

Kolory, typografia i motyw Material aplikacji.
