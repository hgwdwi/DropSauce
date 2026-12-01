package org.koitharu.kotatsu.reader.ui

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.core.view.MenuProvider
import org.koitharu.kotatsu.R

class ReaderMenuProvider(
	private val onOpenMenu: () -> Unit,
	private val onSearchBook: () -> Unit,
	private val onShowUpscalePreview: () -> Unit,
	private val isSearchable: () -> Boolean,
	private val isUpscaleActive: () -> Boolean,
	private val isLandscape: Boolean,
	private val onEpubNavigation: () -> Unit = {},
	private val isEpub: () -> Boolean = { false },
	private val onComicNavigation: () -> Unit = {},
	private val isComicNavigationAvailable: () -> Boolean = { false },
	private val onBookTypography: () -> Unit = {},
	private val isBookTypographyAvailable: () -> Boolean = { false },
	private val onBookWallpaper: () -> Unit = {},
	private val onQuickTypography: () -> Unit = {},
	private val onComicBookZoom: () -> Unit = {},
) : MenuProvider {

	override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
		menuInflater.inflate(R.menu.opt_reader, menu)
		menu.findItem(R.id.action_reader_menu)?.isVisible = !isLandscape
	}

	override fun onPrepareMenu(menu: Menu) {
		menu.findItem(R.id.action_epub_navigation)?.isVisible = isEpub()
		menu.findItem(R.id.action_book_typography)?.isVisible = isBookTypographyAvailable()
		menu.findItem(R.id.action_book_wallpaper)?.isVisible = isBookTypographyAvailable()
		menu.findItem(R.id.action_quick_typography)?.isVisible = isBookTypographyAvailable()
		menu.findItem(R.id.action_comic_navigation)?.isVisible = isComicNavigationAvailable()
		menu.findItem(R.id.action_comic_book_zoom)?.isVisible = isComicNavigationAvailable()
		menu.findItem(R.id.action_epub_search)?.isVisible = isSearchable()
		menu.findItem(R.id.action_upscale_preview)?.isVisible = isUpscaleActive()
	}

	override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
		return when (menuItem.itemId) {
			R.id.action_comic_book_zoom -> {
				onComicBookZoom()
				true
			}

			R.id.action_comic_navigation -> {
				onComicNavigation()
				true
			}

			R.id.action_quick_typography -> {
				onQuickTypography()
				true
			}

			R.id.action_book_wallpaper -> {
				onBookWallpaper()
				true
			}

			R.id.action_book_typography -> {
				onBookTypography()
				true
			}

			R.id.action_epub_navigation -> {
				onEpubNavigation()
				true
			}

			R.id.action_epub_search -> {
				onSearchBook()
				true
			}

			R.id.action_reader_menu -> {
				onOpenMenu()
				true
			}

			R.id.action_upscale_preview -> {
				onShowUpscalePreview()
				true
			}

			R.id.action_info -> {
				// TODO
				true
			}

			else -> false
		}
	}
}
