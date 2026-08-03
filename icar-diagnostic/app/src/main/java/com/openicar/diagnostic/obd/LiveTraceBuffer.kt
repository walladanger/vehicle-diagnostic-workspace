package com.openicar.diagnostic.obd

/**
 * Rolling history for the live-data screen: the last [capacity] samples of each channel.
 *
 * Two jobs. First, keep the raw numbers so a single channel can be drawn against its own
 * scale. Second, hand back a 0..1 version so several channels with wildly different units
 * (7000 RPM next to 14.5 V) can share one set of axes in Merge mode — without that, the
 * voltage trace would be a flat line pinned to the bottom of an RPM-scaled chart.
 *
 * Normalisation is against each channel's declared [LiveMetric.minimum]/[LiveMetric.maximum]
 * rather than the min/max actually seen, so a trace doesn't rescale itself every time a new
 * extreme arrives — a wobble at idle should look like a wobble, not a full-height swing.
 */
class LiveTraceBuffer(val capacity: Int = DEFAULT_CAPACITY) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val series = LinkedHashMap<LiveMetric, ArrayDeque<Double>>()

    /** Append the current value of each metric in [metrics], dropping the oldest past capacity. */
    fun record(data: LiveObdData, metrics: Collection<LiveMetric>) {
        metrics.forEach { metric ->
            val queue = series.getOrPut(metric) { ArrayDeque() }
            queue.addLast(data.value(metric))
            while (queue.size > capacity) queue.removeFirst()
        }
    }

    /** Raw samples, oldest first. Empty when the channel has never been recorded. */
    fun history(metric: LiveMetric): List<Double> = series[metric]?.toList().orEmpty()

    /** The most recent sample, or null if there isn't one yet. */
    fun latest(metric: LiveMetric): Double? = series[metric]?.lastOrNull()

    /** Samples squashed to 0..1 against the channel's declared range, oldest first. */
    fun normalized(metric: LiveMetric): List<Float> =
        history(metric).map { normalize(metric, it) }

    /** Channels that currently hold at least one sample, in the order they were first seen. */
    fun activeMetrics(): List<LiveMetric> = series.keys.filter { series[it]?.isNotEmpty() == true }

    fun clear() = series.clear()

    companion object {
        /** ~80 seconds of history at the 650 ms poll interval the dashboards use. */
        const val DEFAULT_CAPACITY = 120

        /**
         * Squash [value] into 0..1 across the metric's declared range. Values outside the range
         * clamp to the edges rather than running off the chart, and a zero-width range (which
         * would divide by zero) parks the trace in the middle.
         */
        fun normalize(metric: LiveMetric, value: Double): Float {
            val span = metric.maximum - metric.minimum
            if (span <= 0.0) return 0.5f
            val fraction = (value - metric.minimum) / span
            return fraction.coerceIn(0.0, 1.0).toFloat()
        }
    }
}
