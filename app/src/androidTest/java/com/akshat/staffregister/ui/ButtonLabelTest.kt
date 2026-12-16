package com.akshat.staffregister.ui

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.akshat.staffregister.ui.common.TextButton
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The words on the app's own buttons are always there to read. */
@RunWith(AndroidJUnit4::class)
class ButtonLabelTest {
    @get:Rule val compose = createComposeRule()

    private fun labelWidth(buttonWidth: Int, label: String): Float {
        compose.setContent {
            TextButton(onClick = {}, modifier = Modifier.width(buttonWidth.dp)) {
                Icon(Icons.Default.PersonAdd, contentDescription = null)
                Text(label, modifier = Modifier.weight(1f))
            }
        }
        return compose.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot().width.value
    }

    /** A label that fills the rest of its button, such as "New party", once came out with no width at all. */
    @Test fun aLabelThatFillsItsButtonIsShown() = assertTrue(labelWidth(320, "New party \"Newman\"") > 200)

    /** The same when the button is too narrow and the label is scaled down to fit. */
    @Test fun aLabelThatFillsANarrowButtonIsShown() = assertTrue(labelWidth(170, "New party \"Newman\"") > 80)
}
