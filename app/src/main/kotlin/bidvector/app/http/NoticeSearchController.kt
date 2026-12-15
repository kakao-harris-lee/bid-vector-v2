package bidvector.app.http

import bidvector.app.wiring.NoticeSearchQuery
import bidvector.procurement.Notice
import bidvector.sharedkernel.export
import bidvector.workflow.notice.NoticeSearchPage
import bidvector.workflow.notice.NoticeSearchParameters
import bidvector.workflow.notice.NoticeSearchRequest
import bidvector.workflow.notice.parseNoticeSearchParameters
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** 전체 건수 — 페이지 길이와 다른 값이다(legacy `GET /projects/` 가 남긴 채택 가능한 계약 형태). */
const val TOTAL_COUNT_HEADER = "X-Total-Count"

/** 빈 결과의 두 뜻 — 추적표 STR-16 「"조건에 맞는 것이 없다"와 "아직 수집되지 않았다"」. */
const val RESULT_STATE_HEADER = "X-Result-State"

/**
 * 계약이 든 질의 매개변수 이름 — 반복 거부의 판정 대상이다. 문서와의 등식은
 * `OpenApiNoticeSearchContractTest` 의 「문서가 든 질의 매개변수 전수」가 잰다.
 */
private val DECLARED_PARAMETERS =
    listOf("q", "agency", "amountMin", "amountMax", "deadlineFrom", "deadlineTo", "page", "size")

/**
 * 공고 검색 endpoint(M7/7C ①, STR-16 검색 절반) — **읽기 전용**이다. 컨트롤러는
 * `query.search(criteria)` 하나만 부르고 조건 판정을 복제하지 않는다.
 *
 * **질의 값을 전부 `String?` 으로 받는다.** `Long?`·`Int?`·`Instant?` 로 직접 바인딩하면
 * 형식 오류가 프레임워크의 타입 변환 실패(500 경로)로 새거나 조용히 강제 변환된다 — 원문을
 * 받아 순수 파싱([parseNoticeSearchParameters])이 **명시** 검증한다(D-6A3-19 와 같은 규율).
 * 거부는 [InvalidNoticeSearchException] 하나로 400 `INVALID_REQUEST` 가 된다(오류 형태를
 * 만드는 자리는 `ErrorBody.kt` 하나다 — 이 컨트롤러는 `ErrorBody` 를 짓지 않는다).
 *
 * **질의를 읽는 자리는 [readDeclaredValues] 하나다**(verifier r3 R3-M-1 — M7/7C⑤ D-7C5-8 로 그
 * 자리가 이 컨트롤러의 private 사본에서 `DeclaredValue.kt` 의 **공용 자리**로 옮겨졌다:
 * 같은 규율을 쓰는 endpoint 가 둘이 되었고, 술어가 한 자리여야 변이도 한 자리에서 잡힌다).
 * `@RequestParam`
 * 으로 받으면 그 읽기가 **핸들러 바깥**(프레임워크의 인자 해석)에서 일어나, 잘못된 퍼센트
 * 인코딩처럼 **읽기 자체가 깨지는** 입력이 전역 폴백(500)으로 샜다. 읽기를 이 안으로 들이면
 * 그 실패를 같은 거부 하나로 옮길 수 있고, 다른 경로의 거동을 건드리지 않는다.
 */
@RestController
class NoticeSearchController(
    private val notices: NoticeSearchQuery,
) {
    @GetMapping("/api/notices")
    fun search(request: HttpServletRequest): ResponseEntity<List<NoticeSummaryResponse>> {
        val values =
            try {
                request.readDeclaredValues(DECLARED_PARAMETERS)
            } catch (failure: IllegalStateException) {
                unreadableQuery(failure)
            }.rejectingRepeats(::rejectQuery)
        val parameters =
            NoticeSearchParameters(
                text = values.firstValue("q"),
                agencyText = values.firstValue("agency"),
                amountMinWon = values.firstValue("amountMin"),
                amountMaxWon = values.firstValue("amountMax"),
                deadlineFrom = values.firstValue("deadlineFrom"),
                deadlineTo = values.firstValue("deadlineTo"),
                page = values.firstValue("page"),
                size = values.firstValue("size"),
            )
        return when (val parsed = parseNoticeSearchParameters(parameters)) {
            is NoticeSearchRequest.Rejected -> rejectQuery(parsed.reason.name)
            is NoticeSearchRequest.Accepted -> respond(notices.search(parsed.criteria))
        }
    }

    /** 거부 하나를 만드는 **유일한 자리** — 400 `INVALID_REQUEST`(거부 갈래 셋이 같은 예외로 간다). */
    private fun rejectQuery(reason: String): Nothing = throw InvalidNoticeSearchException(reason)

    /** 질의 해석 자체가 깨진 경우 — 원래 실패를 `initCause` 로 단다(응답에는 닿지 않는다). */
    private fun unreadableQuery(failure: Throwable): Nothing =
        throw InvalidNoticeSearchException("질의를 해석할 수 없다").apply { initCause(failure) }

    private fun respond(page: NoticeSearchPage): ResponseEntity<List<NoticeSummaryResponse>> =
        ResponseEntity
            .ok()
            .header(TOTAL_COUNT_HEADER, page.totalCount.toString())
            .header(RESULT_STATE_HEADER, page.state.name)
            .body(page.notices.map(NoticeSummaryResponse::from))
}

/**
 * 공고 요약 하나 — **평탄하다**(D-6A1-20 ⓑ). 금액은 값만 싣지 않고 basis·통화·과세·
 * provenance 와 함께 싣는다(R-BASIS-06 — 값만 있고 출처가 없는 응답을 만들 수 없다).
 *
 * 원시 관측·감사 행·개찰 축·투찰자 이름은 **이 타입에 자리가 없다** — `Notice` 가 그 값을
 * 갖고 있지 않고(검색 질의도 `notice` 표만 읽는다), 키 집합 등식 test 가 그 사실을 잠근다.
 *
 * 속성은 [NoticeCard] 다 — 제안 목록(M7/7C①b)이 같은 카드를 이 값에 위임해 낸다.
 */
data class NoticeSummaryResponse(
    override val noticeNumber: String,
    override val noticeRound: String,
    override val status: String,
    override val title: String?,
    override val demandAgencyName: String?,
    override val noticeAgencyName: String?,
    override val baseAmountWon: Long?,
    override val baseAmountCurrency: String?,
    override val baseAmountBasis: String?,
    override val baseAmountVatTreatment: String?,
    override val baseAmountProvenance: String?,
    override val deadlineAt: String?,
    override val constructionSiteRegion: String?,
    override val awardMethodName: String?,
    override val briefingAt: String?,
    override val briefingPlace: String?,
    override val noticeDetailUrl: String?,
    override val noticeFactsState: String,
) : NoticeCard {
    companion object {
        fun from(notice: Notice): NoticeSummaryResponse {
            val base =
                notice.baseAmount
                    ?.amount
                    ?.export()
            return NoticeSummaryResponse(
                noticeNumber = notice.id.number.value,
                noticeRound = notice.id.round.value,
                status = notice.status.name,
                title = notice.title?.value,
                demandAgencyName = notice.demandAgency?.name?.value,
                noticeAgencyName = notice.noticeAgency?.name?.value,
                baseAmountWon = base?.won,
                baseAmountCurrency = base?.currency?.name,
                baseAmountBasis = base?.basis?.name,
                baseAmountVatTreatment = base?.vatTreatment?.name,
                baseAmountProvenance = base?.provenance?.let(::provenanceLabel),
                deadlineAt = notice.deadlineAt?.toString(),
                constructionSiteRegion = notice.facts.constructionSiteRegion?.value,
                awardMethodName = notice.facts.awardMethodName?.value,
                briefingAt = notice.facts.briefingAt?.toString(),
                briefingPlace = notice.facts.briefingPlace?.value,
                // **받은 주소를 그대로 낸다**(D-4) — 조립하지 않는다. 값이 있다는 것은 네 축을 지났다는
                // 뜻이고(타입의 불변식), 저장된 행에서 온 값도 복원이 그 축을 다시 지났다(D-13).
                noticeDetailUrl = notice.facts.noticeDetailUrl?.value,
                noticeFactsState = notice.facts.observation.name,
            )
        }
    }
}
