package dev.vintem.payments.sample;

import java.time.LocalDate;

/** A merchant's sample history: the seed and the local days it covers. Incomplete while it is being written. */
public record SampleHistory(long seed, LocalDate firstDay, LocalDate lastDay, String timeZone, int days, int payments,
        boolean complete) {}
