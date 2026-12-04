package dev.pocketworker.agent

import android.app.Activity
import android.os.Bundle
import android.widget.*

class FixtureActivity : Activity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val content=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true}
        val edit=EditText(this).apply {contentDescription="검증 입력";setSingleLine(true);showSoftInputOnFocus=false}
        val label=TextView(this).apply {text="시작 상태"}
        val button=Button(this).apply {text="검증 버튼";setOnClickListener {label.text="클릭 성공"}}
        content.addView(edit);content.addView(button);content.addView(label)
        repeat(45){i->content.addView(TextView(this).apply {text="검증 행 "+i; minHeight=110})}
        setContentView(ScrollView(this).apply {fitsSystemWindows=true;addView(content)})
    }
}
