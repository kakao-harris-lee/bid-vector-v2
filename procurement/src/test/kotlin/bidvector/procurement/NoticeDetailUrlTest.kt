package bidvector.procurement

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant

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
        // 교차 확인 — 표준 해석기는 이 여섯을 **읽지 못한다**(던진다). 꼴 매칭의 거부와 같은 답이다.
        probes.forEach { probe -> shouldThrow<URISyntaxException> { URI(probe) } }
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
    fun `허용 목록은 비어 있을 수도 대문자일 수도 없다`() {
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(emptySet()) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf("WWW.G2B.GO.KR")) }
        shouldThrow<IllegalArgumentException> { AllowedNoticeUrlHosts(setOf(" ")) }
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
