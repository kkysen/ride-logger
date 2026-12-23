package dev.khyber.ride

/**
 * An immutable list in pages, for what grows all ride but changes only near its end:
 * [replacingFrom] shares every page before the change with the list it came from,
 * so an update costs its own size, not the ride's, and [commonPrefix] skips the shared pages.
 */
class PagedList<T> private constructor(private val pages: List<List<T>>, override val size: Int) :
    AbstractList<T>(), RandomAccess {
    override fun get(index: Int): T {
        if (index !in 0..<size) throw IndexOutOfBoundsException("$index of $size")
        return pages[index / PAGE][index % PAGE]
    }

    /** The first [from] items, then [tail]. */
    fun replacingFrom(from: Int, tail: List<T>): PagedList<T> {
        require(from in 0..size) { "$from of $size" }
        if (from == size && tail.isEmpty()) return this
        val whole = from / PAGE
        val changed = ArrayList<T>(from % PAGE + tail.size)
        for (i in whole * PAGE..<from) changed.add(get(i))
        changed.addAll(tail)
        val all = ArrayList<List<T>>(whole + changed.size / PAGE + 1)
        all.addAll(pages.subList(0, whole))
        for (i in 0..<changed.size step PAGE) all.add(ArrayList(changed.subList(i, minOf(i + PAGE, changed.size))))
        return PagedList(all, from + tail.size)
    }

    operator fun plus(item: T): PagedList<T> = replacingFrom(size, listOf(item))

    /** The same items; quick for lists sharing pages, since a `StateFlow` and Compose compare each update with the last. */
    override fun equals(other: Any?): Boolean =
        if (other is PagedList<*>) size == other.size && prefix(other) == size else super.equals(other)

    override fun hashCode(): Int = super.hashCode()

    /** How many items at the start are the same in both. */
    fun commonPrefix(other: PagedList<T>): Int = prefix(other)

    private fun prefix(other: PagedList<*>): Int {
        var page = 0
        while (page < minOf(pages.size, other.pages.size) && pages[page] === other.pages[page]) page++
        // The last shared page may be a part of one: it's as long in both.
        var i = minOf(page * PAGE, size, other.size)
        while (i < minOf(size, other.size) && this[i] == other[i]) i++
        return i
    }

    /** The largest of a value over a list's items, remembering each page's, so only pages that changed are looked at again. */
    class Max<T>(private val value: (T) -> Double?) {
        private val seen = ArrayList<Pair<List<T>, Double?>>()

        fun of(list: PagedList<T>): Double? {
            while (seen.size > list.pages.size) seen.removeAt(seen.size - 1)
            for ((i, page) in list.pages.withIndex()) {
                if (seen.getOrNull(i)?.first === page) continue
                val max = page.mapNotNull(value).maxOrNull()
                if (i < seen.size) seen[i] = page to max else seen.add(page to max)
            }
            return seen.mapNotNull { it.second }.maxOrNull()
        }
    }

    companion object {
        private const val PAGE = 256

        fun <T> empty(): PagedList<T> = PagedList(emptyList(), 0)

        fun <T> of(items: List<T>): PagedList<T> = empty<T>().replacingFrom(0, items)
    }
}

/** The first index whose item's [time] is at or after [ns] (items are in time order), or the size if none. */
inline fun <T> List<T>.firstIndexAtOrAfter(ns: Long, time: (T) -> Long): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (time(this[mid]) < ns) lo = mid + 1 else hi = mid
    }
    return lo
}
