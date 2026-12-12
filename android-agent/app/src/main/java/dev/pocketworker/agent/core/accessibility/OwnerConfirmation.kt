package dev.pocketworker.agent.core.accessibility

private val captionSuffix = Regex("""\s+(?:버튼|button)$""", RegexOption.IGNORE_CASE)
internal fun String.buttonCaption() = trim().replace(captionSuffix, "")

private val spacing = Regex("""[\s\p{Z}\u200B·]+""")
private const val brand = "(?:네이버페이|엔페이|n페이|npay|naverpay)"
private const val credit = """[+＋]?\d[\d,]*(?:원|p|포인트)"""
private val rewardAmount = Regex(credit)
private val rewardAction = Regex(
    """(?:$brand)?(?:무료|즉시|최대)?(?:포인트)?(?:$credit)?""" +
        """(?:혜택(?:보기|받기)|적립(?:하기|받기)?(?:혜택보기)?|포인트(?:모으기|받기)|${credit}받기)""" +
        """(?:$credit(?:적립)?)?"""
)
private val rewardHeading = Regex("""$brand(?:혜택|포인트|포인트혜택)?""")
private val payBrand = Regex("""\b(?:n|naver)\s+pay\b""", RegexOption.IGNORE_CASE)
private val clickReward = Regex("""(?:$brand)?(?:클릭하고|클릭시|클릭하면|누르고|누르면|방문하고)(?:포인트)?$credit(?:받기|적립|적립하기)""")
private val balance = Regex("""(?:(?:$brand)?(?:보유|내|잔여)?(?:포인트|머니)(?:잔액)?[:：]?$credit[,|/]?){1,2}""")
private val conditionalOffer = Regex("""(?:스토어)?(?:알림받고|알림받기|소식받고|찜하고)$credit(?:받기|적립)""")
private val conditions = Regex("""(?:동의|허용|승인|알림받|구독|가입|유료|신청|설치|등록|주문|연결|약관)""")
private fun String.compact() = buttonCaption().lowercase().replace(spacing, "")

internal const val MAX_OCR_CREDIT_WON = 100
private val wonAmount = Regex("""\d[\d,.]*원""")
private val clickBadge = Regex("""(?:[nⓃ])?클릭(?:하고|시|하면)?[1-9]\d{0,2}원(?:혜택보기|포인트받기|적립(?:하기)?|받기)?$""")
private val rewardCue = Regex("""혜택보기|포인트(?:받기|적립|모으기)|원적립""")
private val rewardConflict = Regex("""지불|지급하기|청약|보내기|충전|포인트쓰기|사용|전환|차감|교환|수수료|상품가격|판매가|장바구니|기부|정기|납부|찜하기|알림|구독|카드|결재|subscription|signup|register|consent|purchase|checkout|[-−₩$€£]\d""")
private val transactionTitle = Regex("""(?:$brand)?(?:주문결제|결제|송금|이체|포인트사용|포인트전환|충전)(?:확인|하기|진행|내역)?""")
internal fun isTransactionTitle(text: String) = text.length < 48 && transactionTitle.matches(text.compact())

private fun smallWonAmounts(text: String) = wonAmount.findAll(text).map {
    it.value.dropLast(1).toIntOrNull() ?: -1
}.toList()

internal fun clearRewardContext(label: String): Boolean {
    if (label.length > 400) return false
    val plain = payBrand.replace(label, "NPay")
    val compact = plain.compact()
    return !protectedOperation.containsMatchIn(plain) && !protectedOperation.containsMatchIn(compact) &&
        !conditions.containsMatchIn(compact) && !rewardConflict.containsMatchIn(compact) &&
        smallWonAmounts(compact).all { it in 1..MAX_OCR_CREDIT_WON }
}

internal fun verifiedRewardRow(visible: String, labels: List<String>): Boolean {
    if (!clearRewardContext(visible) || !labels.all(::clearRewardContext)) return false
    val pixels = visible.compact()
    val amount = smallWonAmounts(pixels).singleOrNull() ?: return false
    val hints = labels.joinToString(" ").compact()
    if (smallWonAmounts(hints).any { it != amount }) return false
    return clickBadge.containsMatchIn(pixels) || rewardCue.containsMatchIn(pixels) ||
        rewardAmount.matches(pixels) && (clickBadge.containsMatchIn(hints) || rewardCue.containsMatchIn(hints))
}

internal fun isRewardAction(label: String): Boolean {
    if (label.length > 120) return false
    val compact = label.compact()
    if (rewardAction.matches(compact) || clickReward.matches(compact)) return true
    if (clickBadge.containsMatchIn(compact)) return clearRewardContext(label) && smallWonAmounts(compact).size == 1
    return compact.endsWith("혜택보기") && !conditions.containsMatchIn(compact) &&
        !protectedLabel(label) && !protectedLabel(compact)
}

private val protectedOperation = Regex(listOf(
    """결제|송금|이체|출금|입금""",
    """결제수단|카드\s*(?:번호|등록)|계좌|금액|구매|주문\s*(?:하기|확정|내역)|예약\s*결제|정기\s*(?:결제|구독)|구독\s*(?:신청|하기)|청구""",
    """(?:포인트|머니|적립금|캐시)\s*(?:를\s*)?(?:사용|쓰기|쓸게요|차감|전환|교환|보내|선물|인출|충전|환전|환급|기부|결제)|(?:사용|차감)\s*포인트""",
    """탈퇴|삭제|초기화|연결\s*(?:허용|승인)|권한|접근\s*허용|본인\s*확인|인증|로그인|비밀\s*번호|복구\s*(?:코드|키)|보안\s*(?:설정|키)""",
    """\b(?:pay|paying|payment|checkout|buy|purchase|transfer|withdraw|subscribe|subscription|recipient|delete|erase|reset|permission|authorize|authorise|authentication|consent|approve|password|passkey|sign[ -]?in|log[ -]?in|otp|mfa|2fa)\b""",
    """bank account|credit card|billing|account recovery|verification|security key|place order|factory reset|pair device|access token|api key""",
    """(?:spend|use|redeem|donate|send|convert|exchange)\s+(?:your\s+)?points?"""
).joinToString("|"), RegexOption.IGNORE_CASE)
private val price = Regex("""\d[\d,.]*\s*원|[₩$€£]\s*\d""")
private val explicitConsent = Regex("""(?:동의|허용|승인)(?:하기)?|(?:allow|accept|agree)(?: now)?""", RegexOption.IGNORE_CASE)
private val ordinaryPrompt = Regex("""(?:확인|제출|등록|신청)(?:하기)?|(?:ok|yes|confirm|submit|register)(?: now)?""", RegexOption.IGNORE_CASE)

internal fun protectedLabel(label: CharSequence) = protectedOperation.containsMatchIn(label) || price.containsMatchIn(label)
internal fun isRewardHeading(title: String) = title.length <= 40 && rewardHeading.matches(title.compact())
private val benefitSurface = Regex("""(?:$brand)?(?:혜택|포인트혜택|혜택보기|포인트적립|포인트받기|포인트모으기)""")
internal fun isBenefitSurface(title: String) = title.length <= 80 &&
    (benefitSurface.matches(title.compact()) || isRewardAction(title))
internal fun protectedPane(title: String) = protectedLabel(title) && !isRewardHeading(title) && !isRewardAction(title)
internal fun protectedResource(name: String) = protectedLabel(name.replace('_', ' ').replace(payBrand, "NPay"))

internal enum class ControlRisk { READOUT, AMOUNT, INCOMPLETE, PROMPT, PROTECTED }

internal fun buttonRisk(
    label: String, confirm: Boolean, rewardGroup: Boolean = false, publishing: Boolean = false
): ControlRisk? {
    val text = label.buttonCaption()
    if (isRewardAction(text) || rewardGroup && rewardAmount.matches(text.compact())) return null
    val short = text.takeIf { it.length <= 120 }?.compact()
    if (short != null && (balance.matches(short) || conditionalOffer.matches(short))) return ControlRisk.READOUT
    if (protectedOperation.containsMatchIn(text) || explicitConsent.matches(text)) return ControlRisk.PROTECTED
    if (short != null && short.endsWith("혜택보기") && (conditions.containsMatchIn(short) || protectedOperation.containsMatchIn(short))) return ControlRisk.PROTECTED
    if (price.containsMatchIn(text)) return ControlRisk.AMOUNT
    if (confirm && ordinaryPrompt.matches(text) && !publishing) return ControlRisk.PROMPT
    return null
}

internal fun needsOwnerForButton(label: String, confirm: Boolean, rewardGroup: Boolean = false, publishing: Boolean = false) =
    buttonRisk(label, confirm, rewardGroup, publishing) != null
