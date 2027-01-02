/*
 * Copyright (c) 2024 Christians Martínez Alvarado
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
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.music.app

import androidx.preference.PreferenceManager
import androidx.room.Room
import com.music.app.coil.CustomArtistImageManager
import com.music.app.coil.CustomPlaylistImageManager
import com.music.app.core.MusicDatabase
import com.music.app.core.MediaEventBus
import com.music.app.core.audio.AudioOutputObserver
import com.music.app.core.storage.StorageAccessManager
import com.music.app.data.local.EditTarget
import com.music.app.data.local.MediaStoreWriter
import com.music.app.data.local.backup.BackupManager
import com.music.app.data.model.Genre
import com.music.app.data.remote.deezer.DeezerService
import com.music.app.data.remote.github.GitHubService
import com.music.app.data.remote.jsonHttpClient
import com.music.app.data.remote.lastfm.LastFmService
import com.music.app.data.remote.listenbrainz.ListenBrainzService
import com.music.app.data.remote.lyrics.LyricsDownloadService
import com.music.app.data.remote.musicbrainz.MusicBrainzService
import com.music.app.data.remote.provideOkHttp
import com.music.app.data.repository.AlbumRepository
import com.music.app.data.repository.ArtistRepository
import com.music.app.data.repository.AutoEqRepository
import com.music.app.data.repository.GenreRepository
import com.music.app.data.repository.LyricsRepository
import com.music.app.data.repository.NetworkRepository
import com.music.app.data.repository.NetworkRepositoryImpl
import com.music.app.data.repository.PlaylistRepository
import com.music.app.data.repository.RealAlbumRepository
import com.music.app.data.repository.RealArtistRepository
import com.music.app.data.repository.RealAutoEqRepository
import com.music.app.data.repository.RealGenreRepository
import com.music.app.data.repository.RealLyricsRepository
import com.music.app.data.repository.RealPlaylistRepository
import com.music.app.data.repository.RealRepository
import com.music.app.data.repository.RealSearchRepository
import com.music.app.data.repository.RealSmartRepository
import com.music.app.data.repository.RealSongRepository
import com.music.app.data.repository.RealSpecialRepository
import com.music.app.data.repository.Repository
import com.music.app.data.repository.SearchRepository
import com.music.app.data.repository.SmartRepository
import com.music.app.data.repository.SongRepository
import com.music.app.data.repository.SpecialRepository
import com.music.app.playback.QueueStateHolder
import com.music.app.playback.SleepTimer
import com.music.app.playback.equalizer.EqualizerManager
import com.music.app.playback.processor.BalanceAudioProcessor
import com.music.app.playback.processor.ReplayGainAudioProcessor
import com.music.app.playback.usbdac.UsbDacController
import com.music.app.ui.screen.backup.BackupViewModel
import com.music.app.ui.screen.equalizer.EqualizerViewModel
import com.music.app.ui.screen.info.InfoViewModel
import com.music.app.ui.screen.library.LibraryViewModel
import com.music.app.ui.screen.library.albums.AlbumDetailViewModel
import com.music.app.ui.screen.library.artists.ArtistDetailViewModel
import com.music.app.ui.screen.library.folders.FolderDetailViewModel
import com.music.app.ui.screen.library.genres.GenreDetailViewModel
import com.music.app.ui.screen.library.home.HomeViewModel
import com.music.app.ui.screen.library.playlists.PlaylistDetailViewModel
import com.music.app.ui.screen.library.search.SearchViewModel
import com.music.app.ui.screen.library.years.YearDetailViewModel
import com.music.app.ui.screen.lyrics.LyricsViewModel
import com.music.app.ui.screen.onboard.OnboardViewModel
import com.music.app.ui.screen.player.PlayerViewModel
import com.music.app.ui.screen.sleeptimer.SleepTimerViewModel
import com.music.app.ui.screen.tageditor.TagEditorViewModel
import com.music.app.ui.screen.update.UpdateViewModel
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

val networkModule = module {
    factory { jsonHttpClient(okHttpClient = get()) }
    factory { provideOkHttp(context = get()) }
    single { GitHubService(context = androidContext(), client = get()) }
    single { DeezerService(client = get()) }
    single { LastFmService(client = get()) }
    single { ListenBrainzService(client = get()) }
    single { MusicBrainzService(client = get()) }
    single { LyricsDownloadService(client = get()) }
    single { QueueStateHolder() }
}

private val mainModule = module {
    single {
        androidContext().contentResolver
    }
    single {
        PreferenceManager.getDefaultSharedPreferences(androidContext())
    }
    single {
        SleepTimer()
    }
    single {
        BalanceAudioProcessor()
    }
    single {
        ReplayGainAudioProcessor()
    }
    single {
        EqualizerManager(
            context = androidContext(),
            balanceProcessor = get(),
            replayGainProcessor = get(),
            eqRepository = get(),
            audioOutputObserver = get()
        )
    }
    single {
        MediaStoreWriter(contentResolver = get())
    }
    single {
        StorageAccessManager(
            context = androidContext(),
            preferences = get()
        )
    }
    single {
        CustomArtistImageManager(context = androidContext())
    }
    single {
        CustomPlaylistImageManager(context = androidContext())
    }
    single {
        AudioOutputObserver(context = androidContext())
    }
    single {
        UsbDacController(
            context = androidContext(),
            audioOutputObserver = get()
        )
    }
    single {
        MediaEventBus()
    }
    factory {
        BackupManager(
            context = androidContext(),
            repository = get(),
            playCountDao = get(),
            lyricsDao = get(),
            customArtistImageManager = get()
        )
    }
}

private val roomModule = module {
    single {
        Room.databaseBuilder(androidContext(), MusicDatabase::class.java, "music_database.db")
            .addMigrations(
                MusicDatabase.MIGRATION_1_2,
                MusicDatabase.MIGRATION_2_3,
                MusicDatabase.MIGRATION_3_4,
                MusicDatabase.MIGRATION_4_5,
                MusicDatabase.MIGRATION_5_6,
                MusicDatabase.MIGRATION_6_7,
                MusicDatabase.MIGRATION_7_8
            )
            .build()
    }

    factory {
        get<MusicDatabase>().playlistDao()
    }

    factory {
        get<MusicDatabase>().playCountDao()
    }

    factory {
        get<MusicDatabase>().historyDao()
    }

    factory {
        get<MusicDatabase>().queueDao()
    }

    factory {
        get<MusicDatabase>().inclExclDao()
    }

    factory {
        get<MusicDatabase>().lyricsDao()
    }

    factory {
        get<MusicDatabase>().autoEqDao()
    }
}

private val dataModule = module {
    single {
        RealRepository(
            context = androidContext(),
            songRepository = get(),
            albumRepository = get(),
            artistRepository = get(),
            genreRepository = get(),
            smartRepository = get(),
            specialRepository = get(),
            playlistRepository = get(),
            searchRepository = get(),
            networkRepository = get()
        )
    } bind Repository::class

    single {
        RealSongRepository(context = get(), inclExclDao = get())
    } bind SongRepository::class

    single {
        RealAlbumRepository(songRepository = get())
    } bind AlbumRepository::class

    single {
        RealArtistRepository(songRepository = get(), albumRepository = get())
    } bind ArtistRepository::class

    single {
        RealPlaylistRepository(
            context = androidContext(),
            songRepository = get(),
            playlistDao = get()
        )
    } bind PlaylistRepository::class

    single {
        RealGenreRepository(contentResolver = get(), songRepository = get())
    } bind GenreRepository::class

    single {
        RealSearchRepository(
            albumRepository = get(),
            songRepository = get(),
            artistRepository = get(),
            playlistRepository = get(),
            genreRepository = get(),
            specialRepository = get()
        )
    } bind SearchRepository::class

    single {
        RealSmartRepository(
            context = androidContext(),
            songRepository = get(),
            albumRepository = get(),
            artistRepository = get(),
            historyDao = get(),
            playCountDao = get()
        )
    } bind SmartRepository::class

    single {
        RealSpecialRepository(songRepository = get())
    } bind SpecialRepository::class

    single {
        RealLyricsRepository(
            context = androidContext(),
            preferences = get(),
            lyricsDownloadService = get(),
            lyricsDao = get()
        )
    } bind LyricsRepository::class

    single {
        NetworkRepositoryImpl(
            context = androidContext(),
            preferences = get(),
            lastFmService = get(),
            listenBrainzService = get(),
            deezerService = get(),
            musicBrainzService = get()
        )
    } bind NetworkRepository::class

    single {
        RealAutoEqRepository(gitHubService = get(), autoEqDao = get())
    } bind AutoEqRepository::class
}

private val viewModule = module {
    viewModel {
        LibraryViewModel(
            repository = get(),
            inclExclDao = get(),
            customPlaylistImageManager = get(),
            eventBus = get()
        )
    }

    viewModel {
        HomeViewModel(repository = get(), eventBus = get())
    }

    viewModel {
        PlayerViewModel(preferences = get(), queueStateHolder = get(), repository = get())
    }

    viewModel {
        EqualizerViewModel(
            equalizerManager = get(),
            audioOutputObserver = get(),
            usbDacController = get(),
            mediaStoreWriter = get()
        )
    }

    viewModel {
        SleepTimerViewModel(
            application = androidApplication(),
            sleepTimer = get()
        )
    }

    viewModel { (albumId: Long) ->
        AlbumDetailViewModel(
            application = androidApplication(),
            repository = get(),
            albumId = albumId
        )
    }

    viewModel { (artistId: Long, artistName: String?) ->
        ArtistDetailViewModel(
            application = androidApplication(),
            repository = get(),
            artistId = artistId,
            artistName = artistName
        )
    }

    viewModel { (playlistId: Long) ->
        PlaylistDetailViewModel(playlistRepository = get(), playlistId = playlistId)
    }

    viewModel { (genre: Genre) ->
        GenreDetailViewModel(repository = get(), genre = genre)
    }

    viewModel { (year: Int) ->
        YearDetailViewModel(repository = get(), year = year)
    }

    viewModel { (path: String) ->
        FolderDetailViewModel(repository = get(), folderPath = path)
    }

    viewModel {
        SearchViewModel(repository = get())
    }

    viewModel { (target: EditTarget) ->
        TagEditorViewModel(
            repository = get(),
            mediaEventBus = get(),
            customArtistImageManager = get(),
            target = target
        )
    }

    viewModel {
        LyricsViewModel(application = androidApplication(), preferences = get(), repository = get())
    }

    viewModel {
        InfoViewModel(repository = get())
    }

    viewModel {
        UpdateViewModel(updateService = get())
    }

    viewModel {
        BackupViewModel(backupManager = get(), storageAccessManager = get())
    }

    viewModel {
        OnboardViewModel(backupManager = get(), storageAccessManager = get())
    }
}

val appModules = listOf(networkModule, mainModule, roomModule, dataModule, viewModule)