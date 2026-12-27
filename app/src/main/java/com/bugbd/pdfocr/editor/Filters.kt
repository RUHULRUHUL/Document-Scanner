package com.bugbd.pdfocr.editor

import kotlin.math.abs

/**
 * Image processing on plain ARGB pixel arrays, so it can be tested without a device. Every function
 * returns opaque pixels. Sizes that matter visually scale with the image, so that the small preview
 * looks like the full size page.
 */
object Filters {
    private fun r(p: Int) = p shr 16 and 0xFF
    private fun g(p: Int) = p shr 8 and 0xFF
    private fun b(p: Int) = p and 0xFF
    private fun lum(p: Int) = (r(p) * 77 + g(p) * 150 + b(p) * 29) shr 8
    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    /** Applies everything [edit] asks for, in place, except crop and rotation. */
    fun apply(pixels: IntArray, width: Int, height: Int, edit: PageEdit) {
        if (edit.noise > 0) denoise(pixels, width, height, edit.noise)
        if (edit.filter != Filter.ORIGINAL && edit.strength > 0) {
            val before = if (edit.strength < 100) pixels.copyOf() else null
            filter(pixels, width, height, edit.filter)
            if (before != null) blend(pixels, before, edit.strength)
        }
        if (edit.brightness != 0 || edit.contrast != 0) {
            val factor = (100 + edit.contrast) / 100f
            val table = IntArray(256) { ((it - 128) * factor + 128 + edit.brightness * 1.28f).toInt() }
            map(pixels, table)
        }
        if (edit.sharpness > 0) sharpen(pixels, width, height, edit.sharpness)
    }

    private fun filter(pixels: IntArray, width: Int, height: Int, filter: Filter) {
        when (filter) {
            Filter.ORIGINAL -> Unit
            Filter.AUTO -> autoLevels(pixels)
            Filter.MAGIC -> magic(pixels, width, height)
            Filter.BW -> blackAndWhite(pixels, width, height)
            Filter.GRAY -> for (i in pixels.indices) lum(pixels[i]).let { pixels[i] = rgb(it, it, it) }
            Filter.LIGHTEN -> gamma(pixels, 0.65)
            Filter.DARKEN -> gamma(pixels, 1.6)
            Filter.CONTRAST -> map(pixels, IntArray(256) { ((it - 128) * 1.6f + 128).toInt() })
            Filter.CLARITY -> clarity(pixels, width, height)
            // Shadows and whatever shows through from the back become white paper.
            Filter.CLEAN -> {
                magic(pixels, width, height)
                for (i in pixels.indices) if (lum(pixels[i]) > 170) pixels[i] = rgb(255, 255, 255)
            }
            // Coloured pen goes; black print, which has no colour, stays.
            Filter.NO_INK -> {
                magic(pixels, width, height)
                for (i in pixels.indices) {
                    if (colour(pixels[i]) > 60 && lum(pixels[i]) > 40 || lum(pixels[i]) > 200) pixels[i] = rgb(255, 255, 255)
                }
            }
            Filter.WHITEBOARD -> {
                magic(pixels, width, height)
                for (i in pixels.indices) {
                    val p = pixels[i]
                    pixels[i] = if (lum(p) > 200 && colour(p) < 40) rgb(255, 255, 255) else {
                        val grey = lum(p)
                        rgb(grey + (r(p) - grey) * 8 / 5, grey + (g(p) - grey) * 8 / 5, grey + (b(p) - grey) * 8 / 5)
                    }
                }
            }
            // Softens the dot pattern of a photographed screen, then brings edges back.
            Filter.SCREEN -> {
                denoise(pixels, width, height, 100)
                sharpen(pixels, width, height, 40)
            }
            Filter.RESTORE -> restore(pixels, width, height)
        }
    }

    private fun colour(p: Int) = maxOf(r(p), g(p), b(p)) - minOf(r(p), g(p), b(p))

    /** For faded photographs: stretches each colour on its own to undo a cast, then removes specks. */
    private fun restore(pixels: IntArray, width: Int, height: Int) {
        val tables = listOf(::r, ::g, ::b).map { channel ->
            val histogram = IntArray(256)
            for (p in pixels) histogram[channel(p)]++
            var low = 0
            var seen = histogram[0]
            while (low < 255 && seen <= pixels.size / 200) seen += histogram[++low]
            var high = 255
            seen = histogram[255]
            while (high > 0 && seen <= pixels.size / 200) seen += histogram[--high]
            IntArray(256) { if (high - low < 32) it else (it - low) * 255 / (high - low) }
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = rgb(tables[0][r(p)], tables[1][g(p)], tables[2][b(p)])
        }
        denoise(pixels, width, height, 60)
    }

    /** Paints over each dab with the paper colour found in a ring around it. */
    fun erase(pixels: IntArray, width: Int, height: Int, dabs: List<Float>) {
        val ring = IntArray(24)
        for (at in 0 until dabs.size / 3) {
            val cx = (dabs[at * 3] * width).toInt()
            val cy = (dabs[at * 3 + 1] * height).toInt()
            val radius = (dabs[at * 3 + 2] * width).toInt().coerceAtLeast(1)
            for (k in ring.indices) {
                val angle = k * 2 * Math.PI / ring.size
                val x = (cx + Math.cos(angle) * radius * 1.6).toInt().coerceIn(0, width - 1)
                val y = (cy + Math.sin(angle) * radius * 1.6).toInt().coerceIn(0, height - 1)
                ring[k] = pixels[y * width + x]
            }
            // The paper is among the lighter samples; the darker ones are likely writing.
            val fill = ring.sortedBy { lum(it) }[ring.size * 2 / 3]
            for (y in maxOf(cy - radius, 0)..minOf(cy + radius, height - 1)) {
                for (x in maxOf(cx - radius, 0)..minOf(cx + radius, width - 1)) {
                    if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= radius * radius) pixels[y * width + x] = fill
                }
            }
        }
    }

    private fun map(pixels: IntArray, table: IntArray) {
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = rgb(table[r(p)], table[g(p)], table[b(p)])
        }
    }

    private fun gamma(pixels: IntArray, gamma: Double) =
        map(pixels, IntArray(256) { (Math.pow(it / 255.0, gamma) * 255).toInt() })

    private fun blend(pixels: IntArray, before: IntArray, strength: Int) {
        for (i in pixels.indices) {
            val a = before[i]
            val f = pixels[i]
            pixels[i] = rgb(
                r(a) + (r(f) - r(a)) * strength / 100,
                g(a) + (g(f) - g(a)) * strength / 100,
                b(a) + (b(f) - b(a)) * strength / 100
            )
        }
    }

    /** Stretches the 1st to 99th percentile of brightness over the whole range. */
    private fun autoLevels(pixels: IntArray) {
        val histogram = IntArray(256)
        for (p in pixels) histogram[lum(p)]++
        fun percentile(share: Float): Int {
            var seen = 0
            for (level in 0..255) {
                seen += histogram[level]
                if (seen > pixels.size * share) return level
            }
            return 255
        }
        val low = percentile(0.01f)
        val high = percentile(0.99f)
        if (high - low < 16) return
        map(pixels, IntArray(256) { (it - low) * 255 / (high - low) })
    }

    /** Evens out shadows by dividing by the paper brightness around each pixel, then lifts colour. */
    private fun magic(pixels: IntArray, width: Int, height: Int) {
        val block = (maxOf(width, height) / 40).coerceAtLeast(8)
        val columns = (width + block - 1) / block
        val rows = (height + block - 1) / block
        val brightest = IntArray(columns * rows)
        for (y in 0 until height) for (x in 0 until width) {
            val cell = (y / block) * columns + x / block
            val p = pixels[y * width + x]
            if (lum(p) > lum(brightest[cell])) brightest[cell] = p
        }
        // How much of each cell is about that bright: a mere sliver is the blurred edge of something else.
        val near = IntArray(brightest.size)
        val size = IntArray(brightest.size)
        for (y in 0 until height) for (x in 0 until width) {
            val cell = (y / block) * columns + x / block
            size[cell]++
            if (lum(pixels[y * width + x]) * 100 >= lum(brightest[cell]) * 85) near[cell]++
        }
        val paper = paperLight(brightest, BooleanArray(size.size) { near[it] * 5 >= size[it] }, columns, rows)
        for (y in 0 until height) {
            val gy = (y.toFloat() / block - 0.5f).coerceIn(0f, rows - 1f)
            val y0 = gy.toInt()
            val y1 = minOf(y0 + 1, rows - 1)
            val wy = gy - y0
            for (x in 0 until width) {
                val gx = (x.toFloat() / block - 0.5f).coerceIn(0f, columns - 1f)
                val x0 = gx.toInt()
                val x1 = minOf(x0 + 1, columns - 1)
                val wx = gx - x0
                val top = paper[y0 * columns + x0] * (1 - wx) + paper[y0 * columns + x1] * wx
                val bottom = paper[y1 * columns + x0] * (1 - wx) + paper[y1 * columns + x1] * wx
                // A very dark neighbourhood is a picture, not shaded paper: brighten it only a little.
                val gain = 245f / (top * (1 - wy) + bottom * wy).coerceAtLeast(96f)
                val i = y * width + x
                val p = pixels[i]
                val red = r(p) * gain
                val green = g(p) * gain
                val blue = b(p) * gain
                val grey = (red * 77 + green * 150 + blue * 29) / 256
                pixels[i] = rgb(
                    (grey + (red - grey) * 1.25f).toInt(),
                    (grey + (green - grey) * 1.25f).toInt(),
                    (grey + (blue - grey) * 1.25f).toInt()
                )
            }
        }
    }

    /**
     * The light falling on the paper in each cell, from the brightest pixel found there. A cell inside
     * a dark or coloured area holds no paper, so it takes its light from the paper around it: lifting
     * such an area by its own brightness would leave pale patches in it.
     */
    private fun paperLight(brightest: IntArray, solid: BooleanArray, columns: Int, rows: Int): FloatArray {
        val light = FloatArray(brightest.size) { lum(brightest[it]).toFloat() }
        val reference = light.sorted()[(light.size - 1) * 9 / 10].coerceAtLeast(1f)
        fun red(cell: Int) = r(brightest[cell]) / light[cell].coerceAtLeast(1f)
        fun blue(cell: Int) = b(brightest[cell]) / light[cell].coerceAtLeast(1f)
        val bright = light.indices.filter { light[it] >= reference * 0.75f }
        val paperRed = bright.map(::red).sorted()[bright.size / 2]
        val paperBlue = bright.map(::blue).sorted()[bright.size / 2]

        fun neighbours(cell: Int) = buildList(4) {
            if (cell % columns > 0) add(cell - 1)
            if (cell % columns < columns - 1) add(cell + 1)
            if (cell >= columns) add(cell - columns)
            if (cell < columns * (rows - 1)) add(cell + columns)
        }

        fun offTint(cell: Int) = abs(red(cell) - paperRed) + abs(blue(cell) - paperBlue)
        // Two cells each way, to see past the blurred edge of a printed area to the paper beyond it.
        fun brightestAround(cell: Int): Float {
            var best = 0f
            for (y in maxOf(cell / columns - 2, 0)..minOf(cell / columns + 2, rows - 1)) {
                for (x in maxOf(cell % columns - 2, 0)..minOf(cell % columns + 2, columns - 1)) {
                    best = maxOf(best, light[y * columns + x])
                }
            }
            return best
        }

        // Paper has the tint of the page and is not much darker than its brightest parts.
        val known = BooleanArray(light.size) { solid[it] && light[it] >= reference * 0.4f && offTint(it) < 0.3f }
        // A shadow deepens step by step, where print starts at an edge, so follow the paper into the dark.
        val queue = ArrayDeque(known.indices.filter { known[it] })
        while (queue.isNotEmpty()) {
            val from = queue.removeFirst()
            for (to in neighbours(from)) {
                if (!known[to] && solid[to] && offTint(to) < 0.4f && light[to] >= brightestAround(to) * 0.65f) {
                    known[to] = true
                    queue.add(to)
                }
            }
        }

        // Fill the rest inwards from the paper, then even it out so that no step shows.
        val gaps = known.indices.filter { !known[it] }
        if (gaps.size == light.size) return light
        val filled = known.copyOf()
        var left = gaps
        while (left.isNotEmpty()) {
            val layer = left.mapNotNull { cell ->
                neighbours(cell).filter { filled[it] }.takeIf { it.isNotEmpty() }
                    ?.let { around -> cell to around.map { light[it] }.average().toFloat() }
            }
            for ((cell, value) in layer) {
                light[cell] = value
                filled[cell] = true
            }
            left = left.filter { !filled[it] }
        }
        repeat(30) { for (cell in gaps) light[cell] = neighbours(cell).map { light[it] }.average().toFloat() }
        return light
    }

    /** Running sums of brightness, so the average of any rectangle costs four lookups. */
    private fun sums(pixels: IntArray, width: Int, height: Int): LongArray {
        val table = LongArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var row = 0L
            for (x in 0 until width) {
                row += lum(pixels[y * width + x])
                table[(y + 1) * (width + 1) + x + 1] = table[y * (width + 1) + x + 1] + row
            }
        }
        return table
    }

    private inline fun forEachAverage(
        pixels: IntArray, width: Int, height: Int, radius: Int, use: (index: Int, average: Int) -> Unit
    ) {
        val table = sums(pixels, width, height)
        val stride = width + 1
        for (y in 0 until height) {
            val top = maxOf(y - radius, 0)
            val bottom = minOf(y + radius + 1, height)
            for (x in 0 until width) {
                val left = maxOf(x - radius, 0)
                val right = minOf(x + radius + 1, width)
                val sum = table[bottom * stride + right] - table[top * stride + right] -
                    table[bottom * stride + left] + table[top * stride + left]
                use(y * width + x, (sum / ((bottom - top) * (right - left))).toInt())
            }
        }
    }

    /** Compares each pixel with its surroundings, so a shadow does not turn half the page black. */
    private fun blackAndWhite(pixels: IntArray, width: Int, height: Int) {
        forEachAverage(pixels, width, height, (width / 32).coerceAtLeast(4)) { i, average ->
            val value = lum(pixels[i])
            pixels[i] = if (value < average * 0.88f || value < 60) rgb(0, 0, 0) else rgb(255, 255, 255)
        }
    }

    private fun clarity(pixels: IntArray, width: Int, height: Int) {
        forEachAverage(pixels, width, height, (width / 100).coerceAtLeast(2)) { i, average ->
            val p = pixels[i]
            val boost = ((lum(p) - average) * 0.8f).toInt()
            pixels[i] = rgb(r(p) + boost, g(p) + boost, b(p) + boost)
        }
    }

    private fun sharpen(pixels: IntArray, width: Int, height: Int, amount: Int) {
        val source = pixels.copyOf()
        val strength = amount / 100f
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val p = source[i]
            val up = source[i - width]
            val down = source[i + width]
            val left = source[i - 1]
            val right = source[i + 1]
            fun edge(c: (Int) -> Int) = c(p) + ((c(p) * 4 - c(up) - c(down) - c(left) - c(right)) * strength).toInt()
            pixels[i] = rgb(edge(::r), edge(::g), edge(::b))
        }
    }

    /** Median of each 3x3 neighbourhood, chosen by brightness: removes specks but keeps edges. */
    private fun denoise(pixels: IntArray, width: Int, height: Int, amount: Int) {
        val source = pixels.copyOf()
        val keys = IntArray(9)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            var n = 0
            for (dy in -1..1) for (dx in -1..1) {
                val key = lum(source[i + dy * width + dx]) * 16 + n
                var at = n
                while (at > 0 && keys[at - 1] > key) {
                    keys[at] = keys[at - 1]
                    at--
                }
                keys[at] = key
                n++
            }
            val chosen = keys[4] % 16
            val median = source[i + (chosen / 3 - 1) * width + (chosen % 3 - 1)]
            val p = source[i]
            pixels[i] = rgb(
                r(p) + (r(median) - r(p)) * amount / 100,
                g(p) + (g(median) - g(p)) * amount / 100,
                b(p) + (b(median) - b(p)) * amount / 100
            )
        }
    }
}
