// Robolectric (real android.content.ContextWrapper). Activities are MockK mocks.
//
// Contract (FragmentHostLayout.hostActivity): the fragment of a BoostAIChatView / BoostAIAvatarView is
// hosted by the activity that owns the view — found through the view's context (a ThemedReactContext
// wrapping the RN surface's activity) or its root view's context (an RN <Modal> dialog) — never by the
// SDK's ChatViewActivity, which is React's "current activity" while an element renderer is set and a
// chat is open. The current activity is only a fallback, and never when it is a ChatViewActivity.
package com.boostai.reactnative

import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity
import io.mockk.mockk
import no.boostai.sdk.UI.ChatViewActivity
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FragmentHostActivityTest {

    private val rnActivity = mockk<FragmentActivity>(relaxed = true)
    private val chatActivity = mockk<ChatViewActivity>(relaxed = true)
    /** An activity window's DecorView context wraps the application, not the activity. */
    private val appContext = mockk<Context>(relaxed = true)

    @Test
    fun viewContextChain_winsOverTheChatActivityBeingCurrent() {
        // Embedded view mounted while the modal chat is open with an element renderer set
        val themed = ContextWrapper(ContextWrapper(rnActivity))
        assertSame(rnActivity, FragmentHostLayout.hostActivity(themed, ContextWrapper(appContext), chatActivity))
    }

    @Test
    fun rootViewContext_isUsedWhenTheViewContextHasNoActivity() {
        // RN <Modal>: a dialog whose window context wraps the activity
        assertSame(rnActivity, FragmentHostLayout.hostActivity(appContext, ContextWrapper(rnActivity), chatActivity))
    }

    @Test
    fun currentActivity_isOnlyAFallback_andNeverTheChatActivity() {
        assertSame(rnActivity, FragmentHostLayout.hostActivity(appContext, null, rnActivity))
        assertNull(FragmentHostLayout.hostActivity(appContext, null, chatActivity))
        assertNull(FragmentHostLayout.hostActivity(null, null, null))
    }

    @Test
    fun chatActivityInTheChain_isNotAHost() {
        assertNull(FragmentHostLayout.unwrapHostActivity(ContextWrapper(chatActivity)))
        assertSame(rnActivity, FragmentHostLayout.hostActivity(ContextWrapper(chatActivity), null, rnActivity))
    }

    @Test
    fun wrapperWithoutBase_endsTheWalk() {
        assertNull(FragmentHostLayout.unwrapHostActivity(ContextWrapper(null)))
    }
}
