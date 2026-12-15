package bidvector.procurement

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val ALLOWED_HOST = "www.g2b.go.kr"
private val HOSTS = AllowedNoticeUrlHosts(setOf(ALLOWED_HOST))

/** 관측 전건이 이 꼴이다(18D 조사 질의 §H — 스킴 https · 그 호스트 하나 · 네 축 어느 것도 발화 0). */
private const val OBSERVED_SHAPE =
    "https://www.g2b.go.kr/link/PNPE027_01/single/?bidPbancNo=R26BK01662455&bidPbancOrd=000"

/**
 * 원문 주소의 **네 축과 우회 13~16**(M18/18D D-13 · 설계 검토). **값과 순수 함수만** 잰다.
 *
 * **표본은 지은 것이다**(계약 갱신 ② D-19) — 운영 원문에는 이 꼴이 하나도 없다(사용자 정보·포트·대문자·
 * 퍼센트·끝의 점·역슬래시·공백·제어 문자·비ASCII 전부 0). 원문에 없다는 것이 그 축을 빼도 된다는 뜻은
 * 아니므로 **지은 표본으로** 잰다.
 */
class NoticeDetailUrlTest {
    @Test
    fun `관측된 꼴은 받는다 — 값을 고치지 않는다`() {
        NoticeDetailUrl.restore(OBSERVED_SHAPE, HOSTS)?.value shouldBe OBSERVED_SHAPE
    }

    @Test
    fun `축 ① — https 가 아니면 거부다`() {
        NoticeDetailUrl.restore("http://$ALLOWED_HOST/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("javascript:alert(1)", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("data:text/html,<script>1</script>", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("ftp://$ALLOWED_HOST/a", HOSTS).shouldBeNull()
    }

    @Test
    fun `축 ① — 대소문자가 섞인 스킴은 받는다`() {
        NoticeDetailUrl.restore("HTTPS://$ALLOWED_HOST/a", HOSTS).shouldNotBeNull()
    }

    /**
     * 이 축이 없으면 허용 목록이 **허울**이다 — `getHost()` 가 허용 이름을 내는데 브라우저는 `@` 뒤를
     * 호스트로 읽는다. 그 비대칭을 test 가 직접 보인다(아래 둘째 단언).
     */
    @Test
    fun `축 ② — 사용자 정보가 있으면 거부다`() {
        NoticeDetailUrl.restore("https://evil.example@$ALLOWED_HOST/a", HOSTS).shouldBeNull()
        // 표준 해석기는 이 주소의 호스트를 **허용 이름**으로 읽는다 — 그래서 호스트만 보면 지난다.
        URI("https://evil.example@$ALLOWED_HOST/a").host shouldBe ALLOWED_HOST
        // `@` 가 여럿이면 해석기는 **마지막** 것을 경계로 읽는다 — 그 꼴도 이 축이 받는다.
        NoticeDetailUrl.restore("https://a@b@$ALLOWED_HOST/a", HOSTS).shouldBeNull()
    }

    @Test
    fun `축 ③ — 포트가 있으면 거부다`() {
        NoticeDetailUrl.restore("https://$ALLOWED_HOST:8443/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("https://$ALLOWED_HOST:443/a", HOSTS).shouldBeNull()
    }

    @Test
    fun `축 ④ — 허용 목록 밖 호스트는 거부다`() {
        NoticeDetailUrl.restore("https://evil.example/a", HOSTS).shouldBeNull()
    }

    /** 우회 13 — 접미 일치로 견주면 이 둘이 지난다. 정확 일치라 떨어진다. */
    @Test
    fun `우회 13 — 허용 이름으로 끝나거나 시작하는 호스트는 거부다`() {
        NoticeDetailUrl.restore("https://evil-$ALLOWED_HOST/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("https://$ALLOWED_HOST.evil.example/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("https://sub.$ALLOWED_HOST/a", HOSTS).shouldBeNull()
    }

    /** 우회 14 — 대소문자는 접어 받고, 끝의 점·퍼센트·스킴 없는 권한부는 **다른 이름**이라 거부다. */
    @Test
    fun `우회 14 — 대소문자는 접고 끝의 점·퍼센트·스킴 없는 권한부는 거부다`() {
        NoticeDetailUrl.restore("https://WWW.G2B.GO.KR/a", HOSTS).shouldNotBeNull()
        NoticeDetailUrl.restore("https://$ALLOWED_HOST./a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("https://www.g2b.go.%6br/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("//$ALLOWED_HOST/a", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("https://한글.kr/a", HOSTS).shouldBeNull()
    }

    /**
     * **우회 15 — 글자마다 잰다**(설계 검토 문면: 문서 지식으로 두지 않는다).
     *
     * production 은 표준 URI 해석기를 **쓸 수 없다**(`java.net` 은 이 저장소의 전송 표면 패키지이고
     * domain 바깥 참조 허용 목록에도 없다 — 값 객체 KDoc). 그래서 닫힌 꼴 매칭이 그 글자들을 거부하는지
     * 직접 재고, **표준 해석기와 판정이 갈리지 않음**을 같은 표본으로 교차 확인한다(test source set 은
     * 그 게이트들의 모집단이 아니다). 둘이 갈리면 이 test 가 붉는다 — 그때는 꼴을 다시 본다.
     */
    @Test
    fun `우회 15 — 역슬래시·공백·제어 문자는 거부되고 표준 해석기와 판정이 같다`() {
        val probes =
            listOf(
                "https://$ALLOWED_HOST\\@evil.example/a",
                "https://$ALLOWED_HOST/a b",
                "https://$ALLOWED_HOST/a\u0000b",
                "https://$ALLOWED_HOST/a\nb",
                "https://$ALLOWED_HOST/a\tb",
                "https:/\\evil.example/a",
            )

        probes.forEach { probe -> NoticeDetailUrl.restore(probe, HOSTS).shouldBeNull() }
        // 교차 확인 ⓐ — 표준 해석기는 이 여섯을 **읽지 못한다**(던진다). 꼴 매칭의 거부와 같은 답이다.
        probes.forEach { probe -> shouldThrow<URISyntaxException> { URI(probe) } }
    }

    /**
     * **⑤ 양성 쪽 교차 확인** — 닫힌 꼴이 **받는** 것을 표준 해석기도 받는다(네 축 전부 통과).
     *
     * 역방향은 **일부러 성립하지 않는다**: 닫힌 꼴은 표준 해석기보다 **좁다**(비ASCII 경로와 호스트
     * 직후의 `?` 는 표준 해석기가 받고 이 꼴은 거부한다 — 관측에 없는 꼴이라 fail-closed 쪽을 고른다).
     */
    @Test
    fun `받는 표본은 표준 해석기도 받는다`() {
        val accepted =
            listOf(
                OBSERVED_SHAPE,
                "https://$ALLOWED_HOST",
                "https://WWW.G2B.GO.KR/a",
                "https://$ALLOWED_HOST/a%2Fb",
                "https://$ALLOWED_HOST/a?x=1#b",
                // **두 목록은 서로를 가리킨다**(D-33): 꼴을 넓히는 변경은 이 목록과 실 DB 왕복 쪽
                // 표본 목록 **둘 다**에 표본을 더한다(모듈이 달라 한 자리에서 올 수 없다).
                "https://$ALLOWED_HOST?x=1",
                "https://$ALLOWED_HOST#a",
            )

        accepted.forEach { probe -> NoticeDetailUrl.restore(probe, HOSTS).shouldNotBeNull() }
        accepted.forEach { probe ->
            val uri = URI(probe)
            uri.scheme.lowercase() shouldBe "https"
            uri.userInfo.shouldBeNull()
            uri.port shouldBe -1
            uri.host.lowercase() shouldBe ALLOWED_HOST
        }
    }

    /**
     * **① 전체 일치와 끝 앵커** — 꼴은 [Regex.matchEntire] 로만 앵커되고 `$` 를 적지 않는다. 그래서
     * 「끝의 줄바꿈 앞에서 `$` 가 일치한다」는 Java 정규식 관례가 들어올 자리가 없다.
     *
     * **가운데 줄바꿈은 거부**이고, **끝의 줄바꿈은 `trim` 이 걷는다**(D-12 의 경계 — 앞뒤 공백을
     * 걷는다). 그래서 끝 줄바꿈이 든 값은 **받되 저장되는 값에는 줄바꿈이 없다** — 받는 것과 싣는 것이
     * 같은 문자열이라는 성질을 이 test 가 함께 잰다(부분 일치라면 `https://<허용>/a<무엇이든>` 이
     * 지났을 것이므로 그 음성도 둔다).
     */
    @Test
    fun `전체 일치다 — 가운데 줄바꿈은 거부하고 끝 줄바꿈은 걷어 싣는다`() {
        NoticeDetailUrl.restore("$OBSERVED_SHAPE\n", HOSTS)?.value shouldBe OBSERVED_SHAPE
        NoticeDetailUrl.restore("$OBSERVED_SHAPE\n\n", HOSTS)?.value shouldBe OBSERVED_SHAPE
        NoticeDetailUrl.restore("https://$ALLOWED_HOST/a\nb", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("$OBSERVED_SHAPE 뒤에 붙은 말", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("앞에 붙은 말 $OBSERVED_SHAPE", HOSTS).shouldBeNull()
        // **제어 문자는 공백류가 아니다** — Kotlin `trim()` 은 `Character.isWhitespace` 만 깎으므로
        // 끝의 제어 문자는 남아 꼴에서 떨어진다. (Java `String.trim()` 은 U+0020 이하를 전부 깎는다 —
        // 그 차이 때문에 바깥 실측을 Kotlin 과 같은 깎기로 다시 쟀다.)
        NoticeDetailUrl.restore("$OBSERVED_SHAPE\u0001", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("$OBSERVED_SHAPE\u007f", HOSTS).shouldBeNull()
    }

    /**
     * **④ 경로 자리는 닫힌 양성 집합이다.** 부정 클래스(「…를 뺀 전부」)로 두면 아래 넷이 **지나간다**
     * (28 표본 대조의 실측) — 그 가운데 셋은 표준 해석기가 **던지는** 꼴이라, 두 해석기가 갈리는 자리가
     * 열려 있었다는 뜻이다.
     */
    @Test
    fun `경로의 글자 집합이 닫혀 있다 — 비ASCII·각괄호·따옴표·깨진 퍼센트는 거부다`() {
        listOf(
            "https://$ALLOWED_HOST/한글",
            "https://$ALLOWED_HOST/a<b>c",
            "https://$ALLOWED_HOST/a\"b",
            "https://$ALLOWED_HOST/a%zz",
            "https://$ALLOWED_HOST/a|b",
            "https://$ALLOWED_HOST/a^b",
        ).forEach { probe -> NoticeDetailUrl.restore(probe, HOSTS).shouldBeNull() }
    }

    /**
     * **③ 호스트 뒤는 끝이거나 경로·질의·조각의 시작**(`/`·`?`·`#`)이다(D-21 문면). 그 셋 밖의 글자가
     * 호스트 뒤에 오면 매칭이 되지 않으므로, 자격 글자(`@`·`:`)는 **질의 꼴에서도** 떨어진다 — 한 꼴만
     * 재면 「경로 꼴은 막고 질의 꼴은 통과」하는 판이 초록이 된다.
     */
    @Test
    fun `호스트 뒤는 끝이거나 경로·질의·조각의 시작이다`() {
        listOf(
            "https://$ALLOWED_HOST",
            "https://$ALLOWED_HOST/",
            "https://$ALLOWED_HOST?x=1",
            "https://$ALLOWED_HOST#a",
            "https://$ALLOWED_HOST/a?x=1#b",
        ).forEach { probe -> NoticeDetailUrl.restore(probe, HOSTS).shouldNotBeNull() }

        listOf(
            "https://evil.example@$ALLOWED_HOST?x=1",
            "https://$ALLOWED_HOST:8443?x=1",
            "https://evil-$ALLOWED_HOST?x=1",
            "https://$ALLOWED_HOST.evil.example?x=1",
            "https://$ALLOWED_HOST.?x=1",
        ).forEach { probe -> NoticeDetailUrl.restore(probe, HOSTS).shouldBeNull() }
    }

    @Test
    fun `공백뿐인 값과 빈 값은 부재다 — 던지지 않는다`() {
        NoticeDetailUrl.restore("", HOSTS).shouldBeNull()
        NoticeDetailUrl.restore("   ", HOSTS).shouldBeNull()
    }

    @Test
    fun `앞뒤 공백은 걷고 받는다`() {
        NoticeDetailUrl.restore("  $OBSERVED_SHAPE  ", HOSTS)?.value shouldBe OBSERVED_SHAPE
    }

    /**
     * **교차 확인의 알려진 갈래**(D-44). 조각 자리에 `#` 가 **겹쳐** 오는 꼴은 이 꼴이 받고 표준
     * 해석기는 던진다 — 그래서 「이 꼴만 받고 표준 해석기는 거부하는 표본이 0」은 **그 표본 집합 안의
     * 수이지 전칭이 아니다**. 경계는 움직이지 않는다: 겹침은 조각 안의 일이고 잡힌 호스트는 허용 이름
     * 그대로다. 술어를 좁히지 않고 그 갈래를 **여기 반례로 들어 둔다** — 누가 「둘이 늘 같다」로 되읽지
     * 않게.
     */
    @Test
    fun `조각의 샵이 겹친 꼴은 받고 표준 해석기는 던진다 — 알려진 갈래`() {
        val doubled = "https://$ALLOWED_HOST/a#b#c"

        NoticeDetailUrl.restore(doubled, HOSTS)?.value shouldBe doubled
        shouldThrow<URISyntaxException> { URI(doubled) }
        // 목적지는 허용 호스트 그대로다 — 겹침 앞까지가 권한부다.
        URI("https://$ALLOWED_HOST/a#b").host shouldBe ALLOWED_HOST
    }

    /**
     * 우회 16 — **되살리기도 같은 네 축**이다. 허용 목록이 좁아진 뒤의 옛 값(그때는 허용이던 호스트)이
     * 되살아나지 않는다.
     */
    @Test
    fun `우회 16 — 허용 목록이 좁아지면 옛 값은 되살아나지 않는다`() {
        val widerHosts = AllowedNoticeUrlHosts(setOf(ALLOWED_HOST, "old.example"))
        val underWider = NoticeDetailUrl.restore("https://old.example/a", widerHosts)

        underWider.shouldNotBeNull()
        NoticeDetailUrl.restore(underWider.value, HOSTS).shouldBeNull()
    }

    /** 관측 경로도 **같은 축**을 지난다 — 계약 키에 실린 값이 축을 못 지나면 부재다. */
    @Test
    fun `관측 경로도 네 축을 지난다`() {
        val contract = contractFor(FieldConcept.NOTICE_DETAIL_URL)

        NoticeDetailUrl.from(observationWith(OBSERVED_SHAPE), contract, HOSTS)?.value shouldBe OBSERVED_SHAPE
        NoticeDetailUrl.from(observationWith("https://evil.example/a"), contract, HOSTS).shouldBeNull()
        val empty = RawNoticeObservation.of(emptyMap(), SourceEndpoint.NOTICE_LIST, EPOCH)
        NoticeDetailUrl.from(empty, contract, HOSTS).shouldBeNull()
    }

    @Test
    fun `허용 목록의 원소는 꼴의 호스트 글자 집합 안이어야 한다`() {
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(emptySet()) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("WWW.G2B.GO.KR")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf(" ")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("")) }
        // 꼴의 호스트 자리가 받지 않는 글자 — 등재해 두면 **영원히 일치하지 않는** 조용한 무효 원소다.
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("한글.kr")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("host:8443")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("user@host")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("host/path")) }
    }

    /**
     * **대소문자 무시 견주기는 비ASCII 에서도 접는다 — 닿기 전에 꼴이 막는다.** JDK 실측: 켈빈 기호
     * `K`(U+212A)는 `k` 로, 점 없는 `ı`(U+0131)와 점 있는 `İ`(U+0130)는 `i` 로, 긴 `ſ`(U+017F)는
     * `s` 로 접힌다. 그래서 [AllowedNoticeUrlHosts.allows] **혼자서는** 이 호스트들을 허용 이름과 같다고
     * 한다 — 아래가 그것을 잰다. 막는 것은 받는 꼴이다: 호스트 자리가 ASCII 로 닫혀 있어 그 값이 견주기에
     * **닿지 않는다**.
     *
     * 그래서 이 test 는 **꼴의 호스트 자리를 넓히는 변경을 먼저 막는 자리**다 — 넓히면 같은 표본이
     * `restore` 에서 살아나 아래 둘째 줄이 붉어진다.
     */
    @Test
    fun `비ASCII 접힘 글자는 견주기에 닿지 않는다 — 꼴이 먼저 막는다`() {
        val foldingHosts = AllowedNoticeUrlHosts(setOf("site.i.s.example"))
        listOf("site.ı.s.example", "site.İ.s.example", "site.i.ſ.example")
            .forEach { homoglyph ->
                foldingHosts.allows(homoglyph) shouldBe true
                NoticeDetailUrl.restore("https://$homoglyph/a", foldingHosts).shouldBeNull()
            }

        val kelvin = ALLOWED_HOST.replace("k", "K")
        HOSTS.allows(kelvin) shouldBe true
        NoticeDetailUrl.restore("https://$kelvin/a", HOSTS).shouldBeNull()
    }

    /**
     * **길이 축 — 꼴 매칭은 입력 길이만큼 스택을 쓰지 않는다**(D-24). 경로 자리를 「교대를 담은 반복」으로
     * 적으면 실행기가 글자마다 재귀해 긴 값에서 `StackOverflowError` 가 난다 — `Error` 라 러너의 포괄
     * `catch (Exception)` 을 전부 지나쳐 닫힌 어휘 사유와 종료 코드 계약 밖에서 프로세스가 죽는다.
     *
     * 표본을 **수십만 글자**로 잡는다 — 발화 문턱이 스레드 스택 크기에 따라 수백~수만 글자로 움직이므로
     * (리뷰 실측), 문턱보다 한참 큰 자리에서 재야 test 가 스택 설정에 매이지 않는다. **길이 상한은 두지
     * 않는다**(D-12) — 이 test 가 재는 것은 「길면 거부」가 아니라 **「길어도 답을 낸다」**다.
     */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `수십만 글자의 경로도 받고 던지지 않는다`() {
        val long = "https://$ALLOWED_HOST/" + "a".repeat(500_000)

        NoticeDetailUrl.restore(long, HOSTS)?.value shouldBe long
        val fromPath = NoticeDetailUrl.from(observationWith(long), contractFor(FieldConcept.NOTICE_DETAIL_URL), HOSTS)
        fromPath?.value shouldBe long
    }

    /** 같은 길이에 **집합 밖 글자**를 단 값은 거부다 — 거부도 던지지 않고 부재로 답한다(D-24). */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `수십만 글자 뒤에 집합 밖 글자가 붙으면 거부고 던지지 않는다`() {
        val long = "https://$ALLOWED_HOST/" + "a".repeat(500_000) + "\u00e9"

        NoticeDetailUrl.restore(long, HOSTS).shouldBeNull()
        NoticeDetailUrl
            .from(observationWith(long), contractFor(FieldConcept.NOTICE_DETAIL_URL), HOSTS)
            .shouldBeNull()
    }

    /** 퍼센트 꼴의 **긴 반복**도 같다 — 교대의 둘째 갈래가 그 자리를 지난다(D-24). */
    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `퍼센트 꼴의 긴 반복도 받고 깨진 꼬리는 거부한다`() {
        val long = "https://$ALLOWED_HOST/" + "%41".repeat(166_666)

        NoticeDetailUrl.restore(long, HOSTS)?.value shouldBe long
        NoticeDetailUrl.restore(long + "%zz", HOSTS).shouldBeNull()
    }

    /**
     * **해소 자리는 하나이고, 해소되지 않으면 값을 지어내지 않는다**(D-13). 배선 빈이 이 함수를 부르므로
     * 이 한 줄이 「선택 주입·기본 인자·둘째 제공 자리를 두지 않는다」의 근거다 — 정책에 허용 호스트가
     * 없으면 주소 축이 조용히 꺼지는 대신 **기동이 실패한다**.
     */
    @Test
    fun `정책에 허용 호스트가 없으면 값을 지어내지 않고 던진다`() {
        shouldThrow<IllegalStateException> {
            RESOLVED_KONEPS_POLICY.copy(allowedNoticeUrlHosts = null).requireNoticeUrlHosts()
        }
        RESOLVED_KONEPS_POLICY.requireNoticeUrlHosts().allows(ALLOWED_HOST) shouldBe true
    }

    /**
     * `data class` 라 `copy` 가 생긴다 — 불변식은 **주 생성자의 `init`** 에 있으므로 `copy` 로 지은 값도
     * 그것을 지난다(정책 판을 손으로 바꿔 끼우는 길이 불변식을 비껴가지 않는다).
     */
    @Test
    fun `copy 로 지은 허용 목록도 불변식을 지난다`() {
        shouldThrow<IllegalArgumentException> { HOSTS.copy(values = emptySet()) }
        shouldThrow<IllegalArgumentException> { HOSTS.copy(values = setOf("WWW.G2B.GO.KR")) }
        HOSTS.copy(values = setOf("other.example")).allows("OTHER.EXAMPLE") shouldBe true
    }

    private fun observationWith(url: String): RawNoticeObservation =
        RawNoticeObservation.of(
            mapOf(contractFor(FieldConcept.NOTICE_DETAIL_URL).rawName to url),
            SourceEndpoint.NOTICE_LIST,
            EPOCH,
        )

    private companion object {
        val EPOCH: Instant = Instant.parse("2026-12-01T00:00:00Z")

        /** 계약은 **등재된 정책에서** 가져온다 — test 가 계약 인스턴스를 지어내지 않는다. */
        fun contractFor(concept: FieldConcept): KonepsFieldContract =
            RESOLVED_KONEPS_POLICY.fieldContracts.contractsFor(concept).first()
    }
}
