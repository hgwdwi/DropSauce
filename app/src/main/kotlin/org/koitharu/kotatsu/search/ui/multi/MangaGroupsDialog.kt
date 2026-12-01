package org.koitharu.kotatsu.search.ui.multi

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.getTitle
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.search.domain.MangaGroupFilter
import org.koitharu.kotatsu.search.domain.SearchPayload
import org.koitharu.kotatsu.search.domain.UnifiedCandidateGroups

/** Explicit view of completed search results. No network calls or database mutations here. */
internal class MangaGroupsDialog(
    private val activity: SearchActivity,
    private val snapshot: SearchViewModel.MangaGroupSnapshot,
) {
    private var filter = MangaGroupFilter.Filter()

    private fun languageLabel(language: String?): String = when (language) {
        null -> activity.getString(R.string.rc38d_all_languages)
        MangaGroupFilter.UNKNOWN_LANGUAGE -> activity.getString(R.string.rc38b_unknown_language)
        else -> language
    }

    fun show(offset: Int = 0) {
        if (activity.isFinishing || activity.isDestroyed) return
        val groups = MangaGroupFilter.apply(snapshot.entries, filter) { it.hit }
        val page = groups.drop(offset).take(MangaGroupFilter.PAGE_SIZE)
        val title = activity.getString(R.string.rc38d_group_title, groups.size)
        val subtitle = activity.getString(R.string.rc38d_filter_summary, languageLabel(filter.language),
            activity.getString(if (filter.multipleSources) R.string.rc38d_multiple else R.string.rc38d_all_sources))
        val labels = page.map { group ->
            val hit = group.entries.first().hit
            val confidence = when (group.confidence) {
                UnifiedCandidateGroups.Confidence.SINGLE -> ""
                UnifiedCandidateGroups.Confidence.SAME_METADATA -> activity.getString(R.string.rc38b_metadata_match)
                UnifiedCandidateGroups.Confidence.LANGUAGE_UNVERIFIED -> activity.getString(R.string.rc38b_language_unverified)
            }
            listOf(hit.title, hit.author.orEmpty(), activity.getString(R.string.rc38b_sources,
                group.sourceCount, group.entries.size), confidence).filter { it.isNotBlank() }.joinToString("\n")
        }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.rc38d_filters) { _, _ -> filters() }
        // Title subtitle is encoded in a non-selectable header row to keep the list scrollable.
        val header = listOf(subtitle, activity.getString(R.string.rc38d_scope_note),
            if (snapshot.truncated) activity.getString(R.string.rc38d_truncated) else "",
            if (page.isEmpty()) activity.getString(R.string.nothing_found) else "").filter { it.isNotBlank() }.joinToString("\n")
        dialog.setItems(arrayOf(header) + labels) { _, index ->
            if (index == 0) show(offset)
            else versions(page[index - 1], offset)
        }
        if (offset + page.size < groups.size) {
            dialog.setPositiveButton(R.string.rc38d_next) { _, _ -> show(offset + page.size) }
        } else if (offset > 0) {
            dialog.setPositiveButton(R.string.rc38d_first) { _, _ -> show() }
        }
        dialog.show()
    }

    private fun filters() {
        if (activity.isFinishing || activity.isDestroyed) return
        val choices = listOf<String?>(null) + MangaGroupFilter.languages(snapshot.entries) { it.hit }
        val labels = choices.map(::languageLabel).toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.rc38d_language_filter)
            .setSingleChoiceItems(labels, choices.indexOf(filter.language)) { dialog, index ->
                filter = filter.copy(language = choices[index])
                dialog.dismiss()
                show()
            }
            .setNeutralButton(if (filter.multipleSources) R.string.rc38d_all_sources else R.string.rc38d_multiple) { _, _ ->
                filter = filter.copy(multipleSources = !filter.multipleSources)
                show()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> show() }
            .show()
    }

    private fun versions(group: UnifiedCandidateGroups.Group<org.koitharu.kotatsu.search.domain.AggregatedSearchEntry>, offset: Int) {
        val works = group.entries.mapNotNull { (it.payload as? SearchPayload.Native)?.manga }
        if (works.isEmpty()) { show(offset); return }
        val labels = group.entries.mapNotNull { entry ->
            val manga = (entry.payload as? SearchPayload.Native)?.manga ?: return@mapNotNull null
            activity.getString(R.string.rc30_version_label, manga.source.getTitle(activity), manga.title) +
                " · " + languageLabel(UnifiedCandidateGroups.language(entry.hit) ?: MangaGroupFilter.UNKNOWN_LANGUAGE)
        }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.rc30_candidate_versions)
            .setItems(labels) { _, index -> activity.router.openDetails(works[index]) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> show(offset) }
            .show()
    }
}
