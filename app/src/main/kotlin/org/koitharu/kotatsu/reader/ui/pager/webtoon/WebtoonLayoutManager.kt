package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.content.Context
import org.koitharu.kotatsu.core.util.ext.isLowRamDevice
import android.util.AttributeSet
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

@Suppress("unused")
class WebtoonLayoutManager : LinearLayoutManager {

	private var isLowRam = false
	private var isMemoryConstrained = false

	constructor(context: Context) : super(context) {
		isLowRam = context.isLowRamDevice()
	}

	constructor(
		context: Context,
		orientation: Int,
		reverseLayout: Boolean,
	) : super(context, orientation, reverseLayout) {
		isLowRam = context.isLowRamDevice()
	}

	constructor(
		context: Context,
		attrs: AttributeSet?,
		defStyleAttr: Int,
		defStyleRes: Int,
	) : super(context, attrs, defStyleAttr, defStyleRes) {
		isLowRam = context.isLowRamDevice()
	}

	fun setMemoryConstrained(constrained: Boolean) {
		if (isMemoryConstrained != constrained) {
			isMemoryConstrained = constrained
			requestLayout()
		}
	}

	override fun calculateExtraLayoutSpace(state: RecyclerView.State, extraLayoutSpace: IntArray) {
		if (state.hasTargetScrollPosition() && !isLowRam && !isMemoryConstrained) {
			super.calculateExtraLayoutSpace(state, extraLayoutSpace)
			return
		}
		// Retain fewer decoded neighbours on low-RAM devices; drop the extra layout window entirely
		// while the system reports memory pressure. Visible pages remain attached and are not evicted.
		val extra = WebtoonMemoryPolicy.extraLayoutSpace(height, isLowRam, isMemoryConstrained)
		extraLayoutSpace.fill(extra)
	}
}
