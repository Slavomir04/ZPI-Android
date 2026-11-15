package com.example.zpi_android.domain.module.charts

import kotlin.math.abs
import kotlin.math.max

/**
 * Upraszczanie przebiegów do wykresu algorytmem Ramera–Douglasa–Peuckera (RDP).
 *
 * Idea: łączymy pierwszy i ostatni punkt odcinkiem i szukamy punktu, który najbardziej od niego odstaje.
 * Jeśli odstaje o więcej niż ε, zostaje, a każdą z dwóch połówek upraszczamy tak samo. Wynik:
 * - na prostych (albo prawie prostych) fragmentach zostają tylko końce – płaska pauza to 2 punkty, nie 300,
 * - tam, gdzie przebieg szybko się zmienia (start powtórzenia, szczyt prędkości), punktów jest gęsto,
 * - linia narysowana z zachowanych punktów nigdzie nie odbiega od oryginału o więcej niż ε.
 *
 * Odchylenie mierzymy **w pionie** (różnica wartości względem odcinka w tej samej chwili), a nie prostopadle:
 * oś czasu i oś wartości mają różne jednostki, a dla wykresu liczy się błąd wartości.
 *
 * Kilka serii na wspólnej osi czasu (np. lewa i prawa strona) upraszczamy razem: punkt zostaje, gdy jest
 * potrzebny którejkolwiek z nich – wtedy obie mają te same chwile i rysują się na jednym wykresie.
 */
object ChartSimplifier {

    /**
     * Indeksy zachowanych punktów (rosnąco, zawsze z pierwszym i ostatnim).
     *
     * @param times chwile punktów, rosnąco
     * @param series wartości kolejnych serii (każda tej samej długości co [times])
     * @param epsilons dopuszczalny błąd dla każdej serii (w jej jednostkach)
     */
    fun keepIndices(times: LongArray, series: List<FloatArray>, epsilons: List<Float>): IntArray {
        require(series.isNotEmpty() && series.size == epsilons.size) { "Każda seria potrzebuje swojego ε" }
        require(series.all { it.size == times.size }) { "Serie muszą mieć długość osi czasu" }
        require(epsilons.all { it > 0f }) { "ε musi być dodatnie" }
        val n = times.size
        if (n <= 2) return IntArray(n) { it }

        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        // Stos przedziałów zamiast rekurencji – długie serie nie przepełnią stosu wywołań.
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to n - 1)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            if (end - start < 2) continue
            var worstIndex = -1
            var worstRatio = 1.0 // > 1 = odchylenie większe niż ε
            val t0 = times[start].toDouble()
            val span = (times[end] - times[start]).toDouble()
            for (i in start + 1 until end) {
                val fraction = if (span <= 0.0) 0.0 else (times[i] - t0) / span
                for (s in series.indices) {
                    val values = series[s]
                    val expected = values[start] + (values[end] - values[start]) * fraction
                    val ratio = abs(values[i] - expected) / epsilons[s]
                    if (ratio > worstRatio) {
                        worstRatio = ratio
                        worstIndex = i
                    }
                }
            }
            if (worstIndex >= 0) {
                keep[worstIndex] = true
                stack.addLast(start to worstIndex)
                stack.addLast(worstIndex to end)
            }
        }
        return keep.indices.filter { keep[it] }.toIntArray()
    }

    /**
     * Jak [keepIndices], ale najwyżej [maxPoints] punktów: gdy wyjdzie więcej, ε rośnie (×1,5) aż do skutku.
     * Bardzo długa seria dostaje więc nieco większy błąd zamiast nieograniczonej liczby punktów.
     */
    fun simplify(times: LongArray, series: List<FloatArray>, epsilons: List<Float>, maxPoints: Int): IntArray {
        require(maxPoints >= 2) { "Wykres potrzebuje co najmniej 2 punktów" }
        var scale = 1f
        var kept = keepIndices(times, series, epsilons)
        var rounds = 0
        while (kept.size > maxPoints && rounds < MAX_ROUNDS) {
            scale *= EPSILON_GROWTH
            kept = keepIndices(times, series, epsilons.map { it * scale })
            rounds++
        }
        if (kept.size <= maxPoints) return kept
        // Ostateczność (praktycznie nieosiągalna): równomierny wybór z już zachowanych punktów.
        val step = max(1.0, (kept.size - 1).toDouble() / (maxPoints - 1))
        return IntArray(maxPoints) { i -> kept[minOf(kept.size - 1, Math.round(i * step).toInt())] }.distinct().toIntArray()
    }

    private const val EPSILON_GROWTH = 1.5f
    private const val MAX_ROUNDS = 20
}
