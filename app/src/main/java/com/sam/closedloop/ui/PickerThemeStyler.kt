package com.sam.closedloop.ui

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.NumberPicker
import androidx.core.content.ContextCompat
import com.sam.closedloop.R

/** Keeps platform spinner pickers consistent with the app's DayNight palette. */
object PickerThemeStyler {
    fun apply(root: View) {
        styleRecursively(root, insideNumberPicker = false)
    }

    private fun styleRecursively(view: View, insideNumberPicker: Boolean) {
        val isNumberPicker = view is NumberPicker
        val inNumberPicker = insideNumberPicker || isNumberPicker
        val textColor = ContextCompat.getColor(view.context, R.color.text_primary)

        if (isNumberPicker) {
            view.setBackgroundResource(R.drawable.bg_dialog_input)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.textColor = textColor
            }
        }
        if (inNumberPicker && view is EditText) {
            view.setTextColor(textColor)
            view.setHintTextColor(ContextCompat.getColor(view.context, R.color.text_muted))
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                styleRecursively(view.getChildAt(index), inNumberPicker)
            }
        }
    }
}
