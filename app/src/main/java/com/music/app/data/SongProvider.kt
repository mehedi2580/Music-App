package com.music.app.data

import com.music.app.data.model.Song

interface SongProvider {
    val songs: List<Song>
}