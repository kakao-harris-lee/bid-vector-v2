package bidvector.app.http

import bidvector.app.wiring.NoticeNotFoundException
import bidvector.app.wiring.SingleNoticeQuery
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 공고 **단건** 조회(M17/17D ③, 리뷰 §6.2 D) — 지금 워크시트는 검색을 `size=100` 으로 부르고 그
 * 결과에서 공고를 **찾아낸다**. 그 방식은 키로 찾는 조회가 아니라 우연히 같은 페이지에 있기를
 * 바라는 것이고, 공고가 많은 날에는 찾지 못한다.
 *
 * **응답은 검색 행과 같은 타입이다**([NoticeSummaryResponse]) — 같은 사실에 두 모양을 만들지 않는다
 * (화면이 두 형태를 다루지 않아도 되고, 생성 타입도 하나다).
 *
 * **경로 변수가 아니라 질의다**(계약 D-17D-5). 공고번호에는 `/`·`;` 가 들어올 수 있고 그 둘은 경로
 * segment 의 구분자·matrix 변수 구분자라 `{noticeNumber}` 로 받으면 프레임워크의 경로 해석이 키를
 * 자른다 — 그 거동은 이 slice 가 고칠 자리가 아니고, 질의로 두면 애초에 닿지 않는다.
 *
 * **계정 축이 없다** — 공고는 사용자 소유 데이터가 아니라 공공 사실이다(`NoticeDeadlineQueryPort` 가
 * 같은 사실을 적는다). 인증은 `/api` 하위 기본 거부 필터가 덮고, 무인증으로 열리는 자리를 더하지
 * 않는다. 그래서 이 경로는 `AccountScopedRoutes.ROOTS` 에 들지 않는다 — 검색(`/api/notices`)과 같다.
 */
@RestController
class SingleNoticeController(
    private val notices: SingleNoticeQuery,
) {
    /**
     * **`produces` 를 선언한다**(D-6A2b-21 축 · `OpeningResultController` 선례). 이 자리들은 **필수
     * 입력**(질의 칸 · 경로 변수)이 있어, 그것이 없거나 꼴이 아니면 핸들러가 **던진다** — 그러면
     * 협상 실패가 「본문을 쓸 수 없다」로 한 번 더 나고 그 두 번째 실패가 **500** 으로 나간다
     * (라운드 2 실측: 받아들일 수 없는 `Accept` 전수 집합이 `{406, 500}`). `produces` 는 협상을
     * **매핑 단계로** 당겨, 받아들일 수 없는 `Accept` 가 핸들러에 닿기 전에 406 으로 끝낸다.
     */
    @GetMapping(PATH, produces = [MediaType.APPLICATION_JSON_VALUE])
    fun read(request: HttpServletRequest): ResponseEntity<Any> {
        val id = parseBidPriceNoticeIdFromQuery(request)
        return notices
            .find(id)
            ?.let { ResponseEntity.ok<Any>(NoticeSummaryResponse.from(it)) }
            ?: throw NoticeNotFoundException()
    }

    internal companion object {
        /** 검색 뿌리 아래의 고정 segment — `/api/notices` 의 GET 과 경로가 겹치지 않는다. */
        const val PATH = "/api/notices/one"
    }
}
