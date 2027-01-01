package com.bugbd.pdfocr.smart

import com.bugbd.pdfocr.editor.isConvex
import kotlin.math.abs

/** Finds pages in small greyscale pictures (values 0..255). Plain Kotlin, so it is tested off device. */
object Detect {
    /**
     * Corners (top-left, top-right, bottom-right, bottom-left, as fractions) of a light page lying on a
     * darker surface, or null when there is no clear one.
     */
    fun page(gray: IntArray, width: Int, height: Int): List<Float>? {
        val threshold = otsu(gray)
        val seen = BooleanArray(gray.size)
        val queue = IntArray(gray.size)
        var best: IntArray? = null
        var bestSize = 0
        for (start in gray.indices) {
            if (seen[start] || gray[start] <= threshold) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            fun visit(i: Int) {
                if (!seen[i] && gray[i] > threshold) {
                    seen[i] = true
                    queue[tail++] = i
                }
            }
            while (head < tail) {
                val i = queue[head++]
                val x = i % width
                if (x > 0) visit(i - 1)
                if (x < width - 1) visit(i + 1)
                if (i >= width) visit(i - width)
                if (i < gray.size - width) visit(i + width)
            }
            if (tail > bestSize) {
                bestSize = tail
                best = queue.copyOf(tail)
            }
        }
        val blob = best ?: return null
        if (bestSize < gray.size * 0.2f) return null
        // The corners are the points reaching furthest towards each diagonal.
        val topLeft = blob.minBy { it % width + it / width }
        val topRight = blob.maxBy { it % width - it / width }
        val bottomRight = blob.maxBy { it % width + it / width }
        val bottomLeft = blob.minBy { it % width - it / width }
        val corners = listOf(topLeft, topRight, bottomRight, bottomLeft).flatMapIndexed { at, i ->
            val right = if (at == 1 || at == 2) 1 else 0
            val bottom = if (at >= 2) 1 else 0
            listOf((i % width + right).toFloat() / width, (i / width + bottom).toFloat() / height)
        }
        if (!isConvex(corners)) return null
        val area = area(corners)
        // Too small, the whole frame, or a shape the light region does not actually fill.
        if (area < 0.2f || area > 0.97f || bestSize < area * gray.size * 0.85f) return null
        // Paper stands out clearly from what it lies on; a lit patch of desk does not.
        val inside = BooleanArray(gray.size).also { marks -> blob.forEach { marks[it] = true } }
        var paper = 0L
        var around = 0L
        var others = 0
        for (i in gray.indices) {
            if (inside[i]) paper += gray[i] else {
                around += gray[i]
                others++
            }
        }
        if (others == 0 || paper / bestSize < 110 || paper / bestSize - around / others < 60) return null
        return corners
    }

    private fun area(c: List<Float>): Float {
        var sum = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            sum += c[i * 2] * c[j * 2 + 1] - c[j * 2] * c[i * 2 + 1]
        }
        return abs(sum) / 2
    }

    /** The brightness that best separates the picture into a dark and a light group. */
    private fun otsu(gray: IntArray): Int {
        val histogram = IntArray(256)
        gray.forEach { histogram[it]++ }
        val total = gray.sumOf { it.toLong() }
        var weight = 0
        var sum = 0L
        var best = 127
        var spread = 0.0
        for (level in 0..255) {
            weight += histogram[level]
            sum += level.toLong() * histogram[level]
            if (weight == 0 || weight == gray.size) continue
            val difference = sum.toDouble() / weight - (total - sum).toDouble() / (gray.size - weight)
            val between = weight.toDouble() * (gray.size - weight) * difference * difference
            if (between > spread) {
                spread = between
                best = level
            }
        }
        return best
    }

    /** Where an open book folds: the darkest column near the middle, or the middle when none stands out. */
    fun gutter(gray: IntArray, width: Int, height: Int): Float {
        val columns = FloatArray(width) { x -> (0 until height).sumOf { gray[it * width + x] }.toFloat() / height }
        val range = (width * 3 / 10)..(width * 7 / 10)
        val darkest = range.minBy { columns[it] }
        val usual = range.map { columns[it] }.sorted()[range.count() / 2]
        return if (usual - columns[darkest] > 12) (darkest + 0.5f) / width else 0.5f
    }

    /**
     * The box an identity card is lined up in, as corners like those of [page]. Both ratios are width
     * over height.
     */
    fun guide(cardRatio: Float, pictureRatio: Float): List<Float> {
        var w = 0.85f
        var h = w * pictureRatio / cardRatio
        if (h > 0.85f) {
            w *= 0.85f / h
            h = 0.85f
        }
        val left = (1 - w) / 2
        val top = (1 - h) / 2
        return listOf(left, top, 1 - left, top, 1 - left, 1 - top, left, 1 - top)
    }

    /** True when two outlines are close enough to mean the page and the phone are holding still. */
    fun steady(a: List<Float>, b: List<Float>) = a.indices.all { abs(a[it] - b[it]) < 0.02f }
}
