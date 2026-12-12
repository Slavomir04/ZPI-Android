#!/usr/bin/env python3
"""Pomiary transmisji BLE i synchronizacji modułów GIMU z nagrań diagnostycznych aplikacji.

Nagrania CSV zapisuje aplikacja z przełącznikiem „Nagrywaj serie do diagnostyki”
(gałąź test/m1-demo). Skrypt używa tylko wierszy „imu”.

Odsetek próbek liczony jest względem częstotliwości czujnika danego modułu, wyznaczonej
z odstępów jego znaczników czasu: zegar BMI270 każdego modułu odbiega nieco od nominalnych 200 Hz.
Brakujące próbki to luki w znacznikach czasu modułu.

Przykłady:
  python3 pomiary_ble.py transmisja seria_1m.csv --opis "1 moduł, 1 m"
  python3 pomiary_ble.py transmisja seria_2mod_5m.csv --opis "2 moduły, 5 m" --wykres probki.png
  python3 pomiary_ble.py synchronizacja stukanie.csv --wykres synchronizacja.png
"""

import argparse
import csv
import statistics
import sys
from collections import defaultdict

WRAP = 1 << 32
ACCEL_RANGE_G = {0: 2, 1: 4, 2: 8, 3: 16}


def read_imu(path):
    by_device = defaultdict(list)
    with open(path, encoding="utf-8") as f:
        for row in csv.reader(line for line in f if not line.startswith("#")):
            if not row or row[0] != "imu":
                continue
            reception_us, controller_us, device = int(row[1]), int(row[2]), row[3]
            accel_range = int(row[5])
            ax, ay, az = (int(v) for v in row[7:10])
            by_device[device].append((reception_us, controller_us, accel_range, ax, ay, az))
    if not by_device:
        sys.exit(f"{path}: brak wierszy imu - czy to nagranie diagnostyczne GIMU?")
    return by_device


def unwrap(values):
    out = [values[0]]
    for prev, cur in zip(values, values[1:]):
        d = (cur - prev) % WRAP
        if d >= WRAP // 2:
            d -= WRAP
        out.append(out[-1] + d)
    return out


def prepare(samples):
    controller = unwrap([s[1] for s in samples])
    rows = sorted(zip(controller, (s[0] for s in samples), samples))
    unique, last = [], None
    for c, r, s in rows:
        if c != last:
            unique.append((c, r, s))
            last = c
    return unique


def percentile(values, p):
    v = sorted(values)
    if not v:
        return float("nan")
    k = (len(v) - 1) * p / 100
    lo, hi = int(k), min(int(k) + 1, len(v) - 1)
    return v[lo] + (v[hi] - v[lo]) * (k - lo)


def clock_offset(rows):
    return min(r - c for c, r, _ in rows)


def transmission_stats(rows):
    c = [x[0] for x in rows]
    steps = [b - a for a, b in zip(c, c[1:]) if b > a]
    nominal = statistics.median(steps)
    period = statistics.fmean(d for d in steps if d <= 1.5 * nominal)
    span_us = c[-1] - c[0]
    missing, longest = 0, 0
    for d in steps:
        if d > 1.5 * nominal:
            missing += round(d / period) - 1
            longest = max(longest, d)
    packets = defaultdict(int)
    for _, r, _ in rows:
        packets[r] += 1
    offset = clock_offset(rows)
    delays_ms = [(r - cc - offset) / 1000 for cc, r, _ in rows]
    window_us, lows = 5_000_000, []
    start = c[0]
    while start < c[-1]:
        chunk = [(cc, r - cc) for cc, r, _ in rows if start <= cc < start + window_us]
        if len(chunk) > 10:
            cc, low = min(chunk, key=lambda x: x[1])
            lows.append((cc, low))
        start += window_us
    drift_ppm = float("nan")
    if len(lows) >= 3:
        mx = statistics.fmean(x for x, _ in lows)
        my = statistics.fmean(y for _, y in lows)
        sxx = sum((x - mx) ** 2 for x, _ in lows)
        if sxx:
            drift_ppm = -sum((x - mx) * (y - my) for x, y in lows) / sxx * 1e6
    return {
        "probki": len(rows),
        "czas_s": span_us / 1e6,
        "czestotliwosc_czujnika_hz": 1e6 / period,
        "czestotliwosc_hz": (len(rows) - 1) / (span_us / 1e6),
        "odsetek": 100 * len(rows) / (len(rows) + missing),
        "brakujace": missing,
        "najdluzsza_przerwa_ms": longest / 1000,
        "pakiety_na_s": len(packets) / (span_us / 1e6),
        "probek_w_pakiecie_sr": statistics.fmean(packets.values()),
        "probek_w_pakiecie_max": max(packets.values()),
        "opoznienie_p50_ms": percentile(delays_ms, 50),
        "opoznienie_p95_ms": percentile(delays_ms, 95),
        "dryf_ppm": drift_ppm,
    }


def per_second(rows):
    c0 = rows[0][0]
    counts = defaultdict(int)
    for c, _, _ in rows:
        counts[int((c - c0) // 1_000_000)] += 1
    last = max(counts)
    return list(range(last)), [counts[i] for i in range(last)]


def cmd_transmission(args):
    results = []
    for path in args.pliki:
        for device, samples in sorted(read_imu(path).items()):
            rows = prepare(samples)
            if len(rows) < 50:
                print(f"{path} {device}: za mało próbek ({len(rows)}), pomijam")
                continue
            st = transmission_stats(rows)
            results.append((path, device, st, rows))
            print(f"\n{path}  moduł {device}")
            print(f"  czas nagrania            {st['czas_s']:.1f} s, próbek {st['probki']}")
            print(f"  częstotliwość czujnika   {st['czestotliwosc_czujnika_hz']:.1f} Hz")
            print(f"  częstotliwość odbioru    {st['czestotliwosc_hz']:.1f} Hz")
            print(f"  odsetek próbek           {st['odsetek']:.2f} % (brakujących {st['brakujace']})")
            print(f"  najdłuższa przerwa       {st['najdluzsza_przerwa_ms']:.0f} ms")
            print(f"  pakiety                  {st['pakiety_na_s']:.1f}/s, próbek w pakiecie "
                  f"śr. {st['probek_w_pakiecie_sr']:.2f}, maks. {st['probek_w_pakiecie_max']}")
            print(f"  opóźnienie ponad min.    mediana {st['opoznienie_p50_ms']:.1f} ms, "
                  f"95. percentyl {st['opoznienie_p95_ms']:.1f} ms")
            print(f"  dryf zegara modułu       {st['dryf_ppm']:+.0f} ppm względem telefonu")
    if not results:
        sys.exit("brak danych do zestawienia")
    opis = args.opis or "\\todo{konfiguracja}"
    print("\nWiersze do tab:ble-transmisja (konfiguracja & moduł & częstotliwość & odsetek & przerwa):")
    for i, (_, device, st, _) in enumerate(results):
        freq = f"{st['czestotliwosc_hz']:.1f}".replace(".", ",")
        share = f"{st['odsetek']:.2f}".replace(".", ",")
        print(f"  {opis} & {device[-5:]} & {freq} & {share}\\,\\% & {st['najdluzsza_przerwa_ms']:.0f} \\\\")
    if args.wykres:
        plot_rates(results, args.wykres)


def plot_rates(results, out):
    try:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
    except ImportError:
        print("brak matplotlib: pip install matplotlib", file=sys.stderr)
        return
    fig, ax = plt.subplots(figsize=(7, 3))
    for i, (path, device, st, rows) in enumerate(results, 1):
        x, y = per_second(rows)
        ax.step(x, y, where="post", label=f"moduł {device[-5:]}")
    ax.axhline(100, color="0.5", linestyle="--", linewidth=1, label="wymaganie NF01 (100 Hz)")
    ax.set_xlabel("czas [s]")
    ax.set_ylabel("próbki na sekundę")
    ax.set_ylim(bottom=0)
    ax.legend(frameon=False, fontsize=8)
    fig.tight_layout()
    fig.savefig(out, dpi=200)
    print(f"\nwykres: {out}")


def taps(rows, threshold_g, refractory_s):
    offset = clock_offset(rows)
    t_ms = [(c + offset) / 1000 for c, _, _ in rows]
    mag = []
    for _, _, s in rows:
        scale = ACCEL_RANGE_G.get(s[2], 2) / 32768
        mag.append(((s[3] * scale) ** 2 + (s[4] * scale) ** 2 + (s[5] * scale) ** 2) ** 0.5)
    events, last = [], -1e18
    for i in range(1, len(mag)):
        if abs(mag[i] - mag[i - 1]) >= threshold_g and t_ms[i] - last > refractory_s * 1000:
            j = max(range(max(0, i - 2), min(len(mag), i + 5)), key=lambda k: abs(mag[k] - 1))
            events.append(t_ms[j])
            last = t_ms[i]
    return events


def cmd_sync(args):
    devices = read_imu(args.plik)
    if len(devices) < 2:
        sys.exit("synchronizacja wymaga nagrania z dwoma modułami")
    names = sorted(devices)[:2]
    found = {d: taps(prepare(devices[d]), args.prog_g, args.przerwa_s) for d in names}
    for d in names:
        print(f"moduł {d}: wykryte stuknięcia {len(found[d])}")
    a, b = found[names[0]], found[names[1]]
    diffs = []
    for t in a:
        nearest = min(b, key=lambda x: abs(x - t), default=None)
        if nearest is not None and abs(nearest - t) <= args.okno_ms:
            diffs.append(nearest - t)
    if not diffs:
        sys.exit("nie dopasowano stuknięć - zmniejsz --prog-g albo zwiększ --okno-ms")
    absd = [abs(x) for x in diffs]
    period_ms = statistics.median(
        b2 - a2 for a2, b2 in zip(*(lambda r: (r, r[1:]))([c for c, _, _ in prepare(devices[names[0]])])) if b2 > a2) / 1000
    print(f"\nsparowane stuknięcia     {len(diffs)}")
    print(f"różnica B - A            średnio {statistics.fmean(diffs):+.1f} ms, "
          f"mediana {statistics.median(diffs):+.1f} ms")
    print(f"|różnica|                mediana {statistics.median(absd):.1f} ms, maks. {max(absd):.1f} ms")
    print(f"rozdzielczość pomiaru    {period_ms:.1f} ms (okres próbkowania)")
    if len(diffs) > 1:
        print(f"odchylenie standardowe   {statistics.stdev(diffs):.1f} ms")
    print("\nWiersz do tab:ble-synchronizacja (stuknięć & mediana |Δt| & maks. |Δt| & średnia Δt):")
    print(f"  {len(diffs)} & {statistics.median(absd):.1f} & {max(absd):.1f} & "
          f"{statistics.fmean(diffs):+.1f} \\\\".replace(".", ","))
    if args.wykres:
        try:
            import matplotlib
            matplotlib.use("Agg")
            import matplotlib.pyplot as plt
        except ImportError:
            print("brak matplotlib: pip install matplotlib", file=sys.stderr)
            return
        fig, ax = plt.subplots(figsize=(7, 2.6))
        ax.bar(range(1, len(diffs) + 1), diffs, color="0.35")
        ax.axhline(0, color="black", linewidth=0.8)
        ax.set_xlabel("numer stuknięcia")
        ax.set_ylabel("różnica czasu B - A [ms]")
        fig.tight_layout()
        fig.savefig(args.wykres, dpi=200)
        print(f"\nwykres: {args.wykres}")


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="tryb", required=True)
    t = sub.add_parser("transmisja", help="częstotliwość, odsetek próbek, przerwy, opóźnienie")
    t.add_argument("pliki", nargs="+")
    t.add_argument("--opis", help="opis konfiguracji do wiersza tabeli, np. \"2 moduły, 10 m\"")
    t.add_argument("--wykres", help="plik PNG z liczbą próbek na sekundę")
    t.set_defaults(func=cmd_transmission)
    s = sub.add_parser("synchronizacja", help="różnica czasu stuknięć zarejestrowanych przez dwa moduły")
    s.add_argument("plik")
    s.add_argument("--prog-g", type=float, default=0.6, help="skok |a| między próbkami uznawany za stuknięcie")
    s.add_argument("--przerwa-s", type=float, default=0.4, help="minimalny odstęp między stuknięciami")
    s.add_argument("--okno-ms", type=float, default=100, help="maks. różnica przy parowaniu stuknięć")
    s.add_argument("--wykres", help="plik PNG z różnicami czasu")
    s.set_defaults(func=cmd_sync)
    args = p.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
