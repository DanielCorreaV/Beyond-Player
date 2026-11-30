/*
 * Copyright (c) 2026 Beyond Player
 * SafeInstructions.kt is part of Beyond Player, a fork of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package org.oxycblt.auxio.list.adapter

import org.oxycblt.musikr.Song

/**
 * Whether these instructions really turn [old] into [new]. A list updated with instructions that
 * do not describe the change keeps stale rows (covers of the wrong song), so callers rebuild instead.
 */
fun UpdateInstructions.matches(old: List<Song>, new: List<Song>): Boolean {
    val o = old.map { it.uid }
    val n = new.map { it.uid }
    return when (this) {
        is UpdateInstructions.Add ->
            n.size == o.size + size &&
                at >= 0 &&
                at + size <= n.size &&
                (n.subList(0, at) + n.subList(at + size, n.size)) == o
        is UpdateInstructions.Remove ->
            o.size == n.size + size &&
                at >= 0 &&
                at + size <= o.size &&
                (o.subList(0, at) + o.subList(at + size, o.size)) == n
        is UpdateInstructions.Move ->
            o.size == n.size &&
                from in o.indices &&
                to in o.indices &&
                o.toMutableList().also { list -> list.add(to, list.removeAt(from)) } == n
        else -> true
    }
}
