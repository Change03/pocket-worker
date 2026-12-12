package dev.pocketworker.agent

import dev.pocketworker.agent.core.accessibility.isRewardAction
import dev.pocketworker.agent.core.accessibility.needsOwnerForButton
import dev.pocketworker.agent.core.accessibility.protectedPane
import org.junit.Assert.*
import org.junit.Test

class OwnerConfirmationTest {
    @Test fun onlyRecognizedRewardCaptionsExemptAmounts() {
        for (label in listOf("혜택보기", "혜택 보기 버튼", "포인트 적립", "네이버페이 포인트 적립하기",
            "N Pay 10원 적립 혜택보기", "10P 적립", "10원 적립", "포인트 10원 적립", "혜택보기\n+10원",
            "10원 혜택 보기", "1,000원 받기", "포인트 모으기", "혜택 보기 10원 적립")) {
            assertTrue(label, isRewardAction(label))
            assertFalse(label, needsOwnerForButton(label, confirm = true))
        }
        assertFalse(protectedPane("N Pay 혜택"))
        assertTrue(protectedPane("N Pay 결제"))
        assertTrue(protectedPane("Pay"))
        assertTrue(needsOwnerForButton("10원", confirm = true))
        assertFalse(needsOwnerForButton("10원", confirm = true, rewardGroup = true))
    }

    @Test fun ordinaryPromptsFollowTheSwitch() {
        for (label in listOf("확인", "신청하기", "제출", "등록", "OK", "YES", "Confirm", "Submit")) {
            assertTrue(label, needsOwnerForButton(label, confirm = true))
            assertFalse(label, needsOwnerForButton(label, confirm = false))
        }
    }

    @Test fun rewardWordsNeverExcuseATransactionOrAuthorization() {
        for (label in listOf("1,000원 결제 후 10원 적립", "포인트 사용", "포인트 전환", "머니 충전", "포인트 보내기",
            "로그인하고 혜택보기", "권한 허용", "송금", "카드 등록", "삭제", "결제하기", "구매하기",
            "인증 후 적립", "허용", "승인", "동의", "Pay", "Use points", "Transfer", "Allow", "Sign in")) {
            assertFalse(label, isRewardAction(label))
            assertTrue(label, needsOwnerForButton(label, confirm = false, rewardGroup = true))
        }
    }
}
