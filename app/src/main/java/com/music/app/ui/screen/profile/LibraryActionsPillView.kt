package com.music.app.ui.screen.profile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import com.music.app.R
import kotlinx.coroutines.CoroutineScope

/**
 * Shift-style rounded pill action bar for XML Library toolbars containing
 * Search, the 3-line options/sort menu trigger, and the circular Profile avatar.
 */
class LibraryActionsPillView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val searchButton: ImageButton
    private val menuButton: ImageButton
    private val avatarView: ProfileAvatarView

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(44f)
        setPaddingRelative(dp(6f), 0, dp(4f), 0)

        val surfaceColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurfaceContainer,
            0xFF1F1F1F.toInt()
        )
        val outlineColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOutlineVariant,
            0xFF555555.toInt()
        )
        val onSurfaceColor = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurface,
            0xFFFFFFFF.toInt()
        )

        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(22f).toFloat()
            setColor(surfaceColor)
            setStroke(
                dp(1f).coerceAtLeast(1),
                ColorUtils.setAlphaComponent(outlineColor, 77)
            )
        }

        val itemSize = dp(36f)
        val itemGap = dp(2f)

        searchButton = createIconButton(
            iconRes = R.drawable.ic_search_24dp,
            contentDescriptionRes = R.string.search_label,
            tintColor = onSurfaceColor
        )
        addView(
            searchButton,
            LayoutParams(itemSize, itemSize).apply {
                marginEnd = itemGap
            }
        )

        menuButton = createIconButton(
            iconRes = R.drawable.ic_sort_24dp,
            contentDescriptionRes = R.string.action_more,
            tintColor = onSurfaceColor
        )
        addView(
            menuButton,
            LayoutParams(itemSize, itemSize).apply {
                marginEnd = itemGap
            }
        )

        avatarView = ProfileAvatarView(context)
        addView(avatarView, LayoutParams(itemSize, itemSize))
    }

    fun setOnSearchClickListener(onClick: () -> Unit) {
        searchButton.setOnClickListener { onClick() }
    }

    fun setOnMenuClickListener(onClick: (anchor: View) -> Unit) {
        menuButton.setOnClickListener { onClick(it) }
    }

    fun setOnProfileClickListener(onClick: () -> Unit) {
        avatarView.setOnClickListener { onClick() }
    }

    fun bindProfile(profile: UserProfile, scope: CoroutineScope) {
        avatarView.bind(profile, scope)
    }

    private fun createIconButton(
        iconRes: Int,
        contentDescriptionRes: Int,
        tintColor: Int
    ): ImageButton {
        val iconPadding = dp(7f)
        return ImageButton(context).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(tintColor)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
            contentDescription = context.getString(contentDescriptionRes)
            val outValue = TypedValue()
            if (context.theme.resolveAttribute(
                    androidx.appcompat.R.attr.selectableItemBackgroundBorderless,
                    outValue,
                    true
                )
            ) {
                setBackgroundResource(outValue.resourceId)
            } else {
                background = null
            }
        }
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()
}
