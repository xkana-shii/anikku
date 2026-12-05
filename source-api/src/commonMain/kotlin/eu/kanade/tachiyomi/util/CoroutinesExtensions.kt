package eu.kanade.tachiyomi.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

// ANK --> extensions-lib 17 helpers, called by extensions at runtime
suspend fun <A, B> Iterable<A>.parallelMap(f: suspend (A) -> B): List<B> = withContext(Dispatchers.IO) {
    map { async { f(it) } }.awaitAll()
}

fun <A, B> Iterable<A>.parallelMapBlocking(f: suspend (A) -> B): List<B> = runBlocking { parallelMap(f) }

suspend fun <A, B> Iterable<A>.parallelMapNotNull(f: suspend (A) -> B?): List<B> = withContext(Dispatchers.IO) {
    map { async { f(it) } }.awaitAll().filterNotNull()
}

fun <A, B> Iterable<A>.parallelMapNotNullBlocking(f: suspend (A) -> B?): List<B> =
    runBlocking { parallelMapNotNull(f) }

suspend fun <A, B> Iterable<A>.parallelFlatMap(f: suspend (A) -> Iterable<B>): List<B> = withContext(Dispatchers.IO) {
    map { async { f(it) } }.awaitAll().flatten()
}

fun <A, B> Iterable<A>.parallelFlatMapBlocking(f: suspend (A) -> Iterable<B>): List<B> =
    runBlocking { parallelFlatMap(f) }

suspend fun <A, B> Iterable<A>.parallelCatchingFlatMap(f: suspend (A) -> Iterable<B>): List<B> =
    withContext(Dispatchers.IO) {
        map {
            async {
                try {
                    f(it)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }.awaitAll().flatten()
    }

fun <A, B> Iterable<A>.parallelCatchingFlatMapBlocking(f: suspend (A) -> Iterable<B>): List<B> =
    runBlocking { parallelCatchingFlatMap(f) }
// ANK <--
