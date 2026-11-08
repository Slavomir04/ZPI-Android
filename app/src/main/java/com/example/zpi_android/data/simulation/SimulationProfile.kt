package com.example.zpi_android.data.simulation

/**
 * Strona ciała, którą „nosi” symulowany moduł. Potrzebne do testów symetrii (lewa/prawa).
 *
 * @property shortLabel skrót strony w UI („L” / „P”)
 */
enum class SimulatedSide(val shortLabel: String) {
    LEFT("L"),
    RIGHT("P"),
}

/**
 * Zaplanowana utrata połączenia – do testowania zachowania aplikacji, gdy moduł zniknie w trakcie serii.
 *
 * Moduł traci połączenie w trakcie powtórzenia nr [duringRep] (liczonego w obrębie serii symulacji, od 1),
 * raz na każdą serię symulacji. Przez [unreachableForMs] jest „poza zasięgiem”: próby połączenia się nie udają.
 * Potem znów da się z nim połączyć – ale tylko jeśli aplikacja sama spróbuje (jak w prawdziwym BLE).
 *
 * @property duringRep w trakcie którego powtórzenia serii zerwać połączenie (1..repsPerSet)
 * @property unreachableForMs jak długo moduł jest nieosiągalny po zerwaniu
 * @property side który moduł traci połączenie; `null` = wszystkie symulowane moduły
 */
data class ConnectionDrop(
    val duringRep: Int = 3,
    val unreachableForMs: Long = 4_000,
    val side: SimulatedSide? = null,
) {
    init {
        require(duringRep >= 1) { "duringRep liczymy od 1" }
        require(unreachableForMs >= 0)
    }
}

/**
 * Parametry powtarzalnego przebiegu ruchu symulowanych modułów GIMU.
 *
 * Wszystkie symulowane urządzenia korzystają z jednego profilu i jednej osi czasu, więc ich powtórzenia
 * wypadają w tych samych chwilach (jak przy ćwiczeniu dwiema rękami). Różnią się tylko stroną:
 * słabsza strona ma amplitudę zmniejszoną do [symmetryPercent] %, a prawa strona może być opóźniona o [rightSideLagMs].
 *
 * Ten sam profil i to samo [seed] dają zawsze identyczne próbki – testy i wyniki da się odtworzyć.
 */
data class SimulationProfile(
    /** Nazwa wyświetlana w panelu symulacji. */
    val name: String,
    /** Czas jednego powtórzenia (ruch w górę i w dół). */
    val repDurationMs: Int = 2_000,
    /** Krótki bezruch między powtórzeniami w serii. */
    val restBetweenRepsMs: Int = 400,
    /** Liczba powtórzeń, po których następuje długa pauza. */
    val repsPerSet: Int = 8,
    /** Długa pauza po [repsPerSet] powtórzeniach (np. odpoczynek między seriami). */
    val pauseBetweenSetsMs: Int = 6_000,
    /** Bezruch na samym początku strumienia (czujnik leży, użytkownik się ustawia). */
    val leadInMs: Int = 1_500,
    /** Szczytowe przyspieszenie liniowe silniejszej strony w m/s². */
    val amplitudeMs2: Float = 4.5f,
    /** Losowa (ale powtarzalna) zmienność amplitudy kolejnych powtórzeń, w %. Wspólna dla obu stron. */
    val amplitudeVariationPercent: Int = 10,
    /** Symetria 0–100 %: 100 = obie strony identycznie, 80 = słabsza strona ma 80 % amplitudy silniejszej. */
    val symmetryPercent: Int = 100,
    /** Strona silniejsza (ma pełną amplitudę). Bez znaczenia przy [symmetryPercent] = 100. */
    val dominantSide: SimulatedSide = SimulatedSide.RIGHT,
    /** O ile prawa strona porusza się później od lewej (asymetria czasowa). */
    val rightSideLagMs: Int = 0,
    /** Szum pomiarowy akcelerometru (odchylenie, m/s²). */
    val noiseMs2: Float = 0.05f,
    /** Odsetek utraconych pakietów BLE (0 = brak strat). */
    val packetLossPercent: Int = 0,
    /** Ziarno losowości – ten sam profil i to samo ziarno dają identyczne próbki. */
    val seed: Long = 20_260_101L,
    /** Zaplanowana utrata połączenia w trakcie serii; `null` = połączenie stabilne. */
    val connectionDrop: ConnectionDrop? = null,
) {
    init {
        require(repDurationMs > 0 && restBetweenRepsMs >= 0 && repsPerSet > 0 && pauseBetweenSetsMs >= 0 && leadInMs >= 0)
        require(symmetryPercent in 0..100 && packetLossPercent in 0..100 && amplitudeVariationPercent in 0..100)
        require(connectionDrop == null || connectionDrop.duringRep <= repsPerSet) { "Zerwanie musi wypaść w trakcie serii" }
    }

    /** Wartość symetrii, którą powinien wyliczyć moduł analizy (do testów). */
    val expectedSymmetryPercent: Int get() = symmetryPercent

    /** Strona dominująca, którą powinien wskazać moduł analizy; `null` przy pełnej symetrii. */
    val expectedDominantSide: SimulatedSide? get() = if (symmetryPercent >= 100) null else dominantSide

    /** Gotowe profile ruchu wybierane w panelu symulacji. */
    companion object {
        /** Obie strony identycznie, równe tempo. */
        val SYMMETRIC = SimulationProfile(name = "Symetryczny, równe tempo")
        /** Słabsza lewa strona: 85 % amplitudy prawej. */
        val ASYMMETRIC_RIGHT = SimulationProfile(name = "Asymetria 85 %, silniejsza prawa", symmetryPercent = 85, dominantSide = SimulatedSide.RIGHT)
        /** Słabsza prawa strona (70 % amplitudy lewej), dodatkowo opóźniona o 80 ms. */
        val ASYMMETRIC_LEFT = SimulationProfile(
            name = "Asymetria 70 %, silniejsza lewa, prawa spóźniona",
            amplitudeMs2 = 5.5f,
            symmetryPercent = 70,
            dominantSide = SimulatedSide.LEFT,
            rightSideLagMs = 80,
        )
        /** Wolne powtórzenia (3 s), po 5 w serii, 12 s pauzy między seriami. */
        val SLOW_WITH_PAUSES = SimulationProfile(
            name = "Wolne tempo, długie pauzy",
            repDurationMs = 3_000,
            restBetweenRepsMs = 700,
            repsPerSet = 5,
            pauseBetweenSetsMs = 12_000,
            amplitudeMs2 = 3.5f,
        )
        /** Symetryczny ruch z utratą 10 % pakietów BLE. */
        val WEAK_SIGNAL = SimulationProfile(name = "Słaby zasięg (10 % utraconych pakietów)", packetLossPercent = 10)
        /** Wszystkie moduły tracą połączenie w 3. powtórzeniu i są osiągalne znów po 4 s (mieści się w oknie na ponowne połączenie). */
        val DROP_SHORT = SimulationProfile(
            name = "Zerwanie połączenia na 4 s (3. powtórzenie)",
            connectionDrop = ConnectionDrop(duringRep = 3, unreachableForMs = 4_000),
        )
        /** Prawy moduł traci połączenie w 3. powtórzeniu na 30 s – test symetrii z jednym modułem i przekroczenia czasu. */
        val DROP_LONG_RIGHT = SimulationProfile(
            name = "Prawy moduł znika na 30 s (3. powtórzenie)",
            connectionDrop = ConnectionDrop(duringRep = 3, unreachableForMs = 30_000, side = SimulatedSide.RIGHT),
        )

        /** Wszystkie gotowe profile w kolejności wyświetlania. */
        val PRESETS: List<SimulationProfile> =
            listOf(SYMMETRIC, ASYMMETRIC_RIGHT, ASYMMETRIC_LEFT, SLOW_WITH_PAUSES, WEAK_SIGNAL, DROP_SHORT, DROP_LONG_RIGHT)
    }
}
