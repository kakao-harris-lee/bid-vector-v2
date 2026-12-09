package bidvector.procurement

/**
 * 원문 주소가 닿을 수 있는 **호스트의 닫힌 집합**(M18/18D D-13 · D-19) — 금지 목록이 아니라 허용
 * 목록이다. 값은 수집 정책 데이터의 칸([KonepsCollectionPolicyData.allowedNoticeUrlHosts])이고 리터럴은
 * 값 객체·어댑터·SQL 어디에도 없다.
 *
 * **견주기는 정확 일치다**(우회 13). 접미 일치(`endsWith`)로 두면 허용 이름으로 **끝나는** 남의 호스트
 * (`evil-<허용이름>` · `<허용이름>.evil.example`)가 지난다. 그래서 이 타입이 `contains` 하나만
 * 내놓고 호출부가 자기 술어를 짓지 못하게 한다.
 *
 * 원소는 **소문자**다(우회 14) — `init` 가 그것을 요구하고, 묻는 쪽은 이미 소문자로 고친 호스트를 준다.
 * 끝의 점(`<허용이름>.`)은 **다른 이름**이므로 집합에 넣지 않는 한 떨어진다.
 */
@JvmInline
value class AllowedNoticeUrlHosts(
    val values: Set<String>,
) {
    init {
        require(values.isNotEmpty()) { "허용 호스트 집합은 비어 있을 수 없다 — 비면 주소 축이 조용히 전부 거부다" }
        require(values.all { it.isNotBlank() && it == it.lowercase() }) {
            "허용 호스트는 공백이 아닌 소문자여야 한다: $values"
        }
    }

    /** 정확 일치 하나 — 접미·부분 일치 술어를 호출부가 짓지 못하게 이 함수만 내놓는다. */
    fun allows(host: String): Boolean = host in values
}

/**
 * 그 정책 판이 든 허용 호스트 — **없으면 선다**(M18/18D D-13 · 값을 지어내지 않는다, D-6F1-6 과 같은 규율).
 *
 * 배선과 test 가 같은 자리에서 읽는다 — 허용 호스트 리터럴의 사본이 생기지 않는 입구다.
 */
fun KonepsCollectionPolicyData.requireNoticeUrlHosts(): AllowedNoticeUrlHosts =
    allowedNoticeUrlHosts ?: error("수집 정책에 허용 호스트가 없다 — 원문 주소 축을 열 수 없다")

/**
 * 공고 원문 주소(`bidNtceDtlUrl`, M18/18D D-13) — **밖에서 온 주소가 화면의 링크가 되는 자리**다.
 * 그래서 이 타입의 **불변식은 「네 축을 지난 주소」**이고, 생성 경로 전부가 그 축을 지난다:
 *
 *   ① 스킴이 `https` 다(대소문자 무시).
 *   ② 사용자 정보가 없다 — `https://evil.example@<허용이름>/` 는 **호스트만 보면 지나는데** 브라우저는
 *      `@` 뒤를 호스트로 읽는다. 이 축이 없으면 허용 목록이 허울이다.
 *   ③ 포트가 없다.
 *   ④ 호스트가 허용 목록에 **정확히** 있다([AllowedNoticeUrlHosts]).
 *
 * **표준 URI 해석기를 쓰지 않는다 — 쓸 수 없다**(M18/18D 구현 실측). `java.net` 은 이 저장소에서
 * **전송 표면 패키지**로 등재돼 있고(`collection.transport.surface-packages` — 「JDK 전송」) domain
 * 모듈의 바깥 참조 허용 목록(`package.allowed.byclass`·`class.allowed.api`)에도 없다. 그 해석기를
 * 쓰려면 **경계 둘을 함께 넓혀야** 하고(소스 층 게이트 · 바이트코드 ArchUnit 층 · 전송 표면 게이트가
 * 셋 다 붉었다), 그 패키지의 형제(`java.net.URL`)는 실제로 I/O 를 연다. 경계를 넓히지 않는다.
 *
 * 그래서 **열린 파싱이 아니라 닫힌 꼴 매칭**이다 — 받을 꼴을 하나 적고 그 밖은 전부 거부한다
 * (금지 목록이 아니라 허용 목록, 설계 검토 「열거인가 구성인가」와 같은 방향). 그 꼴이 네 축을
 * **구조로** 든다: 호스트 자리의 문자 집합에 `@`·`:` 가 없어 사용자 정보와 포트는 **꼴에서 떨어지고**,
 * 경로 자리의 문자 집합에 역슬래시·공백류·제어 문자가 없어 우회 15 의 글자도 그 자리에서 떨어진다.
 * 비ASCII 호스트·퍼센트로 적은 호스트 글자도 호스트 문자 집합 밖이다.
 *
 * **표준 해석기와의 교차 확인은 test 가 한다** — test source set 은 이 게이트들의 모집단이 아니라
 * (production 소스·클래스만 본다) 그 자리에서 같은 표본을 `java.net.URI` 에도 먹여 **둘의 판정이
 * 갈리지 않음**을 잰다. 갈리면 그 test 가 붉는다.
 *
 * **생성 경로는 둘이고 둘 다 같은 축을 지난다.**
 *   * [from] — 관측에서 만든다. [KonepsFieldContract] 를 **요구한다**: 그 타입의 생성자·`of()` 는
 *     procurement 밖에서 `internal` 이므로(`FieldContract.kt`) 어댑터는 procurement 가 이미 발급한 계약을
 *     **전달**할 수만 있고 스스로 지어낼 수 없다 — 계약 밖 키에서 임의 주소를 읽는 길이 구조로 막힌다
 *     ([AttachmentUrl] 의 선례).
 *   * [restore] — 저장된 행에서 되살린다. **같은 네 축을 다시 지난다**(D-13): 허용 목록이 좁아진 뒤의 옛
 *     값이 실리지 않고, 되살리기가 검증을 비키는 뒷문이 되지 않는다. 거부된 값은 **부재**로 읽고 던지지
 *     않는다(그 행의 다른 사실은 멀쩡하다).
 *
 * 생성자가 `private` 이라 **이 둘 밖의 생성 경로가 없다** — procurement 밖 모듈에서 검증 없이 이 타입을
 * 만드는 코드는 컴파일되지 않는다.
 *
 * **길이 상한을 두지 않는다**(D-12) — 네 축이 그 자리를 진다(허용 호스트 **안의** 경로·질의는 경계 밖이고,
 * 조달청 자신이 그 경로로 다른 곳에 넘기면 지난다 — 설계 검토 「막지 않는 것」).
 */
@ConsistentCopyVisibility
data class NoticeDetailUrl private constructor(
    val value: String,
) {
    companion object {
        /**
         * **받을 꼴 하나** — `https://<호스트>` + 선택 경로. 받는 집합을 **구성으로** 정하므로 「해석한
         * 뒤 검사한다」보다 좁다: 서버의 해석기와 브라우저의 해석기가 달리 읽을 글자가 애초에 들어올
         * 자리가 없다.
         *
         *   * **앵커는 [Regex.matchEntire] 하나가 든다** — 꼴에 `^`·`$` 를 적지 않는다. 그 둘을 적으면
         *     `$` 가 **끝의 줄바꿈 앞에서도** 일치하는 Java 정규식 관례 때문에 「어디까지가 전부인가」가
         *     두 자리에 적히고, 읽는 사람이 그 둘 가운데 어느 것이 서는지 세어야 한다.
         *   * 스킴은 리터럴 `https://` — 대소문자는 `IGNORE_CASE` 가 접는다(우회 14).
         *   * 호스트 자리는 `[A-Za-z0-9.-]` 뿐이다 — `@`(사용자 정보)·`:`(포트)·퍼센트·비ASCII 가
         *     **문자 집합 밖**이라 그 꼴은 매칭 자체가 되지 않는다. 끝의 점은 매칭되지만 허용 목록의
         *     원소와 **다른 이름**이라 정확 일치에서 떨어진다. **호스트 이름 자체가 이 꼴에 없다** —
         *     글자 집합만 정하고 허용 여부는 [AllowedNoticeUrlHosts] 의 정확 일치가 정한다(D-13).
         *   * 호스트 뒤는 **끝이거나 `/`** 다. `?`·`#` 가 호스트 **직후**에 오는 꼴은 받지 않는다 —
         *     관측에 그 꼴이 없고(조사 질의 §H), 받지 않는 쪽이 fail-closed 다. 그 둘은 경로 **안**에서는
         *     받는다(허용 호스트 안의 경로·질의는 이 slice 가 막는 것이 아니다 — 설계 검토 「막지 않는 것」).
         *   * 경로 자리는 **닫힌 양성 집합**이다 — RFC 3986 이 경로·질의·조각에 쓰는 글자
         *     (unreserved `A-Za-z0-9._~-` · sub-delims `!$&'()*+,;=` · `:@` · 구분자 `/?#`)와, 퍼센트는
         *     **`%` + 16진 두 자리**로만. 부정 클래스(「…를 뺀 전부」)로 두면 비ASCII·각괄호·따옴표·깨진
         *     퍼센트가 **지나간다**(28 표본 대조에서 그 넷이 실제로 지났고, 그 가운데 셋은 표준 해석기가
         *     던지는 꼴이다 — 즉 두 해석기가 갈리는 자리가 열려 있었다).
         */
        private val ACCEPTED_SHAPE =
            Regex(
                """https://([A-Za-z0-9.-]+)(/(?:[A-Za-z0-9._~!$&'()*+,;=:@/?#-]|%[0-9A-Fa-f]{2})*)?""",
                RegexOption.IGNORE_CASE,
            )

        /** 관측 경로 — 계약을 요구한다(위 KDoc). 계약 키에 값이 없거나 네 축을 못 지나면 `null`. */
        fun from(
            observation: RawNoticeObservation,
            contract: KonepsFieldContract,
            allowedHosts: AllowedNoticeUrlHosts,
        ): NoticeDetailUrl? = observation.valueOf(contract)?.let { accepted(it, allowedHosts) }

        /** 되살리기 경로 — 저장된 문자열도 **같은 네 축**을 지난다(D-13). 거부는 `null`(부재). */
        fun restore(
            stored: String,
            allowedHosts: AllowedNoticeUrlHosts,
        ): NoticeDetailUrl? = accepted(stored, allowedHosts)

        /**
         * **네 축의 유일한 자리.** 두 생성 경로가 이 함수를 지나므로 한쪽만 느슨해지는 길이 없다.
         * 값은 **자르거나 고치지 않는다** — 앞뒤 공백만 걷고(상류가 그것을 싣는 것은 관측됐다) 그 밖은
         * 받거나 거부한다.
         */
        private fun accepted(
            raw: String,
            allowedHosts: AllowedNoticeUrlHosts,
        ): NoticeDetailUrl? {
            val trimmed = raw.trim()
            val host =
                ACCEPTED_SHAPE
                    .matchEntire(trimmed)
                    ?.groupValues
                    ?.get(1)
                    ?.lowercase()
            return if (host != null && allowedHosts.allows(host)) NoticeDetailUrl(trimmed) else null
        }
    }
}
