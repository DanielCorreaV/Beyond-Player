/*
 * Copyright (c) 2021 Auxio Project
 * SearchAdapter.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.search

import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.oxycblt.auxio.list.BasicHeader
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.PlainDivider
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.adapter.SimpleDiffCallback
import org.oxycblt.auxio.list.recycler.AlbumViewHolder
import org.oxycblt.auxio.list.recycler.ArtistViewHolder
import org.oxycblt.auxio.list.recycler.BasicHeaderViewHolder
import org.oxycblt.auxio.list.recycler.DividerViewHolder
import org.oxycblt.auxio.list.recycler.GenreViewHolder
import org.oxycblt.auxio.list.recycler.PlaylistViewHolder
import org.oxycblt.auxio.list.recycler.SongViewHolder
import org.oxycblt.auxio.music.youtube.YtArtistItem
import org.oxycblt.auxio.music.youtube.YtArtistViewHolder
import org.oxycblt.auxio.music.youtube.YtArtistsRow
import org.oxycblt.auxio.music.youtube.YtArtistsRowViewHolder
import org.oxycblt.auxio.music.youtube.YtResultItem
import org.oxycblt.auxio.music.youtube.YtResultViewHolder
import org.oxycblt.auxio.music.youtube.YtStatusItem
import org.oxycblt.auxio.music.youtube.YtStatusViewHolder
import org.oxycblt.auxio.music.youtube.YtSuggestionItem
import org.oxycblt.auxio.music.youtube.YtSuggestionViewHolder


import org.oxycblt.auxio.music.youtube.YtTrack
import org.oxycblt.musikr.Album
import org.oxycblt.musikr.Artist
import org.oxycblt.musikr.Genre
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song

/**
 * An adapter that displays search results.
 *
 * @param listener An [SelectableListListener] to bind interactions to.
 * @author Alexander Capehart (OxygenCobalt)
 */
class SearchAdapter(
    private val listener: SelectableListListener<Music>,
    private val onYtClick: (YtTrack) -> Unit,
    private val onSuggestionClick: (String) -> Unit,
    private val onSuggestionFill: (String) -> Unit,
    private val onYtMore: ((android.view.View, YtTrack) -> Unit)? = null,
    private val onYtArtist: ((org.oxycblt.auxio.music.youtube.ExploreItem) -> Unit)? = null,
) :
    SelectionIndicatorAdapter<Item, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    override fun getItemViewType(position: Int) =
        when (getItem(position)) {
            is Song -> SongViewHolder.VIEW_TYPE
            is Album -> AlbumViewHolder.VIEW_TYPE
            is Artist -> ArtistViewHolder.VIEW_TYPE
            is Genre -> GenreViewHolder.VIEW_TYPE
            is Playlist -> PlaylistViewHolder.VIEW_TYPE
            is YtResultItem -> YtResultViewHolder.VIEW_TYPE
            is YtStatusItem -> YtStatusViewHolder.VIEW_TYPE
            is YtSuggestionItem -> YtSuggestionViewHolder.VIEW_TYPE
            is YtArtistItem -> YtArtistViewHolder.VIEW_TYPE
            is YtArtistsRow -> YtArtistsRowViewHolder.VIEW_TYPE


            is PlainDivider -> DividerViewHolder.VIEW_TYPE
            is BasicHeader -> BasicHeaderViewHolder.VIEW_TYPE
            else -> super.getItemViewType(position)
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        when (viewType) {
            SongViewHolder.VIEW_TYPE -> SongViewHolder.from(parent)
            AlbumViewHolder.VIEW_TYPE -> AlbumViewHolder.from(parent)
            ArtistViewHolder.VIEW_TYPE -> ArtistViewHolder.from(parent)
            GenreViewHolder.VIEW_TYPE -> GenreViewHolder.from(parent)
            PlaylistViewHolder.VIEW_TYPE -> PlaylistViewHolder.from(parent)
            DividerViewHolder.VIEW_TYPE -> DividerViewHolder.from(parent)
            BasicHeaderViewHolder.VIEW_TYPE -> BasicHeaderViewHolder.from(parent)
            YtResultViewHolder.VIEW_TYPE -> YtResultViewHolder.from(parent)
            YtStatusViewHolder.VIEW_TYPE -> YtStatusViewHolder.from(parent)
            YtSuggestionViewHolder.VIEW_TYPE -> YtSuggestionViewHolder.from(parent)
            YtArtistViewHolder.VIEW_TYPE -> YtArtistViewHolder.from(parent)
            YtArtistsRowViewHolder.VIEW_TYPE -> YtArtistsRowViewHolder.from(parent)


            else -> error("Invalid item type $viewType")
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is Song -> (holder as SongViewHolder).bind(item, listener)
            is Album -> (holder as AlbumViewHolder).bind(item, listener)
            is Artist -> (holder as ArtistViewHolder).bind(item, listener)
            is Genre -> (holder as GenreViewHolder).bind(item, listener)
            is Playlist -> (holder as PlaylistViewHolder).bind(item, listener)
            is BasicHeader -> (holder as BasicHeaderViewHolder).bind(item)
            is YtResultItem -> (holder as YtResultViewHolder).bind(item, onYtClick, onYtMore)
            is YtStatusItem -> (holder as YtStatusViewHolder).bind(item)
            is YtSuggestionItem ->
                (holder as YtSuggestionViewHolder).bind(item, onSuggestionClick, onSuggestionFill)
            is YtArtistItem ->
                (holder as YtArtistViewHolder).bind(item) { onYtArtist?.invoke(it) }
            is YtArtistsRow ->
                (holder as YtArtistsRowViewHolder).bind(item) { onYtArtist?.invoke(it) }



        }
    }

    private companion object {
        /** A comparator that can be used with DiffUtil. */
        val DIFF_CALLBACK =
            object : SimpleDiffCallback<Item>() {
                override fun areContentsTheSame(oldItem: Item, newItem: Item) =
                    when (oldItem) {
                        is Song if newItem is Song ->
                            SongViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Album if newItem is Album ->
                            AlbumViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Artist if newItem is Artist ->
                            ArtistViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Genre if newItem is Genre ->
                            GenreViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is Playlist if newItem is Playlist ->
                            PlaylistViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is PlainDivider if newItem is PlainDivider ->
                            DividerViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is BasicHeader if newItem is BasicHeader ->
                            BasicHeaderViewHolder.DIFF_CALLBACK.areContentsTheSame(oldItem, newItem)

                        is YtResultItem if newItem is YtResultItem -> oldItem == newItem

                        is YtStatusItem if newItem is YtStatusItem -> oldItem == newItem

                        is YtSuggestionItem if newItem is YtSuggestionItem -> oldItem == newItem

                        is YtArtistItem if newItem is YtArtistItem -> oldItem == newItem

                        is YtArtistsRow if newItem is YtArtistsRow -> oldItem == newItem



                        else -> false
                    }
            }
    }
}
