package dev.smartdialer.sample

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.sample.telecom.SimulatedTelecom

/**
 * The telecom gateway for sample pages: a pretend phone with two SIMs, `sample:sim-1` and
 * `sample:sim-2`, which are SIM 1 and 2 of the sample contacts. Use it from the main thread.
 */
fun sampleTelecom(time: TimeSource): SimulatedTelecom = SimulatedTelecom(time::now)
