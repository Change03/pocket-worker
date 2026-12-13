package dev.pocketworker.agent

import android.app.Activity
import android.os.Bundle
import android.widget.*

class FixtureActivity : Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        if (DynamicNotebookActivity.finishNextLaunch) {
            DynamicNotebookActivity.finishNextLaunch = false
            finish()
            return
        }
        val content=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true}
        val edit=EditText(this).apply {contentDescription="검증 입력";setSingleLine(true);showSoftInputOnFocus=false}
        val label=TextView(this).apply {text="시작 상태"}
        val button=FrameLayout(this).apply {
            importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setOnClickListener { label.text="클릭 성공" }
            addView(TextView(context).apply {
                text="검증 버튼"
                importantForAccessibility=android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES
                gravity=android.view.Gravity.CENTER
            },FrameLayout.LayoutParams(-1,-1))
        }
        val toolbar=LinearLayout(this).apply {
            gravity=android.view.Gravity.END
            addView(button,LinearLayout.LayoutParams(190,100))
        }
        content.addView(toolbar);content.addView(edit);content.addView(label)
        repeat(45){i->content.addView(TextView(this).apply {text="검증 행 "+i; minHeight=110})}
        setContentView(ScrollView(this).apply {fitsSystemWindows=true;addView(content)})
    }
}
