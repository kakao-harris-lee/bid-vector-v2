package bidvector.app.http

import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.lang.reflect.Modifier

/**
 * D-6A3-20 — 이 패키지의 계약·표면 test 들이 공유하는 YAML 로딩·스키마 조회 헬퍼(sizeGate 분리,
 * `PredictionContractTest`→`PredictionAdditiveContractTest` 선례와 같은 이유 — 파일당 500줄 한도,
 * v2-지침서 §5). 같은 코드를 복제하지 않도록 여기 한 곳에 모은다(v2-지침서 §5 「중복 금지」).
 *
 * 영향 범위를 적는 이유(code-review r4 L-5): 이 KDoc 은 「이 로더를 바꾸면 무엇이 영향을 받나」를
 * 보러 오는 자리다. 작게 적혀 있으면 과소평가하게 된다. **그래서 이름을 열거하지 않는다** — 앞 판은
 * 넷을 이름으로 들었고 그 목록은 소비자가 늘면서 조용히 낡았다(M10/10B 착수 실측: 열여덟). 지금
 * 쓰는 자리는 `loadOpenApiSpec` 호출부를 찾아 센다.
 */
@Suppress("UNCHECKED_CAST")
internal fun loadOpenApiSpec(): Map<String, Any?> {
    val specProperty =
        requireNotNull(System.getProperty("bidvector.openapi.spec")) {
            "bidvector.openapi.spec 시스템 프로퍼티가 없다"
        }
    return parseOpenApiSpec(File(specProperty).readText())
}

/**
 * **중복 키를 거부한다**(code-review r3 Q3 · 계약 D-7D-6). SnakeYAML 의 기본값은
 * `allowDuplicateKeys = true` 라, 같은 키가 둘 있으면 **뒤 값이 조용히 이긴다**.
 *
 * 그 침묵은 이 로더를 쓰는 **계약 test 들의 집합 등식**을 비대칭으로 만든다: 중복이 목록을
 * 좁히면 등식이 RED 로 떨어지지만(fail-closed), 넓히거나 원래 선언을 살리면 **초록이다**.
 * (수를 적지 않는 이유는 이 파일 머리말과 같다 — 하드코딩한 계수는 소비자가 늘면서 조용히
 * 낡는다. 앞 판이 여기 「세」라고 적었고 실측과 어긋났다.)
 * 수정 r2 의 변이 M27 이 정확히 그 경우였다 — 이미 `security:` 를 가진 operation 에 둘째
 * `security:` 를 더했는데 원래 선언이 이겨 문서가 바뀌지 않았고, 변이가 초록이 됐다. 그래서
 * 그 라운드는 「문서에 선언을 **더하는** 변이는 판정 근거로 쓰지 않는다」는 **우회책**을 적었다.
 * 이 한 줄이 그 우회를 불필요하게 만든다.
 *
 * **같은 함정을 닫은 선례가 이 저장소에 있다** — `ArchitecturePolicy.duplicateKeys` 는
 * `java.util.Properties` 가 중복 키에서 마지막만 남기는 것을 원문 줄 계수로 잡는다. `.properties`
 * 쪽만 닫혀 있고 YAML 쪽은 열려 있던 상태를 여기서 맞춘다.
 *
 * 소비자 간 불일치도 함께 줄어든다: 같은 계약 파일을 읽는 `openapi-typescript`(js-yaml)는 중복
 * 키에서 **던진다**. 이제 두 소비자가 유효성을 같은 기준으로 본다.
 */
@Suppress("UNCHECKED_CAST")
internal fun parseOpenApiSpec(text: String): Map<String, Any?> =
    Yaml(LoaderOptions().apply { isAllowDuplicateKeys = false }).load<Map<String, Any?>>(text)

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.schema(name: String): Map<String, Any?> =
    ((this["components"] as Map<String, Any?>)["schemas"] as Map<String, Any?>)[name] as Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.propertyKeys(schemaName: String): Set<String> =
    (schema(schemaName)["properties"] as Map<String, Any?>).keys

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.requiredKeys(schemaName: String): Set<String> =
    ((schema(schemaName)["required"] as? List<String>) ?: emptyList()).toSet()

/**
 * 스키마 속성의 **닫힌 어휘**. 선언이 없거나 비면 **던진다**.
 *
 * 읽기가 `null`·빈 목록을 답으로 내면 그 칸을 쓰는 집합 등식이 **공허하게 초록**이 된다 —
 * 어휘를 다시 `type: string` 으로 내리는 변이가 정확히 그 길이고, 그 변이는 생성 타입을 거쳐
 * web 의 전수 검사까지 함께 공허하게 만든다(M10/10B). 그래서 선언 부재를 답이 아니라 실패로 둔다.
 *
 * 같은 모양의 `private` 사본이 **여럿** 있다(`["enum"]` 읽기 호출부를 찾아 센다) — **또 하나를
 * 만들지 않도록** 여기 둔다(v2-지침서 §5 「중복 금지」). 그것들을 이 자리로 모으는 것은 별 정리다.
 *
 * 수를 적지 않는 이유는 위 머리말과 같다 — 하드코딩한 계수는 소비자가 늘면서 조용히 낡는다.
 * 앞 판이 여기 「세」라고 적었고 실측과 어긋났다(cr r0 L-1).
 */
internal fun Map<String, Any?>.propertyEnum(
    schemaName: String,
    property: String,
): List<String> {
    val subject = propertySubject(schemaName, property)
    return declaredEnum(subject, propertyDefinition(schemaName, property)).asVocabulary(subject)
}

/**
 * **배열 칸**의 닫힌 어휘(M17/17C). 같은 fail-closed 성질을 쓴다 — 선언이 없거나 비면 던진다.
 *
 * [propertyEnum] 과 가르는 이유는 선언 꼴이다: 배열은 어휘가 `items.enum` 에 산다. 그 한 홉을
 * 호출자마다 다시 적으면 이 패키지에 같은 사본이 또 생긴다(중복 래칫이 센다).
 */
internal fun Map<String, Any?>.propertyItemEnum(
    schemaName: String,
    property: String,
): List<String> {
    val subject = "$schemaName 의 $property 배열 원소"
    return declaredEnum(subject, propertyItemsSchema(schemaName, property)).asVocabulary(subject)
}

/**
 * **배열 원소의 스키마**(M17/17C) — 평탄 계약에서 원소는 스칼라이거나 깊이 1 객체다. 없으면 던진다
 * (읽기가 빈 Map 을 답으로 내면 그 칸을 쓰는 키 집합 등식이 공허하게 초록이 된다).
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.propertyItemsSchema(
    schemaName: String,
    property: String,
): Map<String, Any?> {
    val definition = propertyDefinition(schemaName, property)
    return requireNotNull(definition["items"] as? Map<String, Any?>) {
        "$schemaName 의 $property 칸이 배열이 아니다 — items 선언이 없다"
    }
}

/**
 * `paths.<path>.<method>` 의 operation(M17/17C). `responses` 밖의 선언(`security`·`parameters`)을
 * 보는 test 가 자기 경로 탐색을 또 적지 않도록 여기 둔다. 없으면 던진다.
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.operationOf(
    path: String,
    method: String,
): Map<String, Any?> {
    val paths = requireNotNull(this["paths"] as? Map<String, Any?>) { "문서에 paths 가 없다" }
    val pathItem = requireNotNull(paths[path] as? Map<String, Any?>) { "문서에 경로 $path 가 없다" }
    return requireNotNull(pathItem[method] as? Map<String, Any?>) { "$path 에 $method 이 없다" }
}

/**
 * `paths.<path>.<method>.parameters` 의 `in: query` 항목들(M18/18C) — 경로 탐색은 [operationOf] 가
 * 한다. 선언이 없으면 **빈 목록**이다(「매개변수가 없다」와 「문서가 깨졌다」는 [operationOf] 가 가른다).
 *
 * 같은 모양의 `private` 사본이 계약 test **셋**에 있었고 18C 가 넷째를 만들려다 중복 래칫에 걸렸다 —
 * 그래서 여기로 모으고 그 셋을 이 자리로 보냈다(머리말의 다른 헬퍼들이 미룬 정리를 이 축에서는 했다).
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.queryParametersOf(
    path: String,
    method: String,
): List<Map<String, Any?>> {
    val parameters = operationOf(path, method)["parameters"] as? List<Map<String, Any?>> ?: emptyList()
    return parameters.filter { it["in"] == "query" }
}

/**
 * DTO 의 **선언 필드 이름**(M17/17C). 계약의 키 집합과 맞대는 쪽이다 — 합성·정적 멤버를 뺀다.
 *
 * 같은 모양의 `private` 사본이 이 패키지의 계약 test 들에 있다. **또 하나를 만들지 않도록** 여기
 * 두고, 기존 사본을 이 자리로 모으는 것은 별 정리다(이 파일 머리말의 다른 헬퍼들과 같은 처지).
 */
internal fun declaredFieldNames(type: Class<*>): Set<String> =
    type.declaredFields
        .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
        .map { it.name }
        .toSet()

/**
 * **깊이 1 객체 원소의 칸 어휘**(M17/17C). 좌표가 「스키마 이름 + 칸」이 아니라 「원소 스키마 +
 * 칸」이라 [propertyEnum] 으로는 가리킬 수 없다. 성질은 같다 — 선언이 없거나 비면 던진다.
 *
 * 수신자는 [propertyItemsSchema] 가 낸 원소 스키마다.
 */
internal fun Map<String, Any?>.itemPropertyEnum(
    property: String,
    subjectPrefix: String,
): List<String> {
    val subject = "$subjectPrefix 의 $property 칸"
    return declaredEnum(subject, itemPropertyDefinition(property, subjectPrefix)).asVocabulary(subject)
}

/**
 * 깊이 1 객체 원소의 **`null` 을 어휘에 함께 싣는 칸**(M17/17C 수정 r2) — [nullablePropertyEnum] 의
 * 원소 쪽 형제다. 성질이 그쪽과 같다: `nullable: true` 와 열거의 `null` 원소를 **함께** 요구하고
 * 돌려주는 것은 `null` 을 뺀 어휘다.
 *
 * 호출자가 `properties[…] as Map` · `enum as List<String?>` 을 **맨 캐스트로 적지 않도록** 여기
 * 둔다(cr N-5). 맨 캐스트는 선언이 사라지면 읽을 수 없는 캐스트 오류를 내고, 그 실패는 「문서가
 * 그 자리를 잃었다」를 말해 주지 않는다.
 */
internal fun Map<String, Any?>.nullableItemPropertyEnum(
    property: String,
    subjectPrefix: String,
): List<String> {
    val subject = "$subjectPrefix 의 $property 칸"
    return nullableVocabularyOf(subject, itemPropertyDefinition(property, subjectPrefix))
}

/**
 * `null` 을 함께 싣는 칸의 **공통 읽기** — 두 좌표(스키마 칸 · 깊이 1 원소 칸)가 이 본문을
 * 나눠 쓴다. 본문을 사본으로 두면 중복 래칫이 그 짝을 센다(실측: 10 줄 56 토큰).
 */
private fun nullableVocabularyOf(
    subject: String,
    definition: Map<String, Any?>,
): List<String> {
    val declared = declaredEnum(subject, definition)
    require(declared.any { it == null }) {
        "$subject: enum 이 null 을 싣지 않았다 — 실제로 나가는 null 을 엄격한 검증기가 거부한다"
    }
    require(definition["nullable"] == true) {
        "$subject: nullable 선언이 없다 — 어휘가 실은 null 을 선언이 나르지 않는다"
    }
    return declared.filterNotNull().asVocabulary(subject)
}

/** 깊이 1 객체 원소의 **칸 집합**(M17/17C 수정 r2 · cr N-5). 선언이 없으면 던진다. */
internal fun Map<String, Any?>.itemPropertyKeys(subjectPrefix: String): Set<String> = itemProperties(subjectPrefix).keys

/**
 * 깊이 1 객체 원소의 **required 집합**(M17/17C 수정 r2 · cr N-5). 선언이 없으면 빈 집합이다
 * ([requiredKeys] 와 같은 꼴) — 그 부재는 「required 가 둘이다」를 요구하는 쪽에서 RED 로 나온다.
 * `properties` 부재는 여기서도 던진다(원소 스키마가 아닌 것을 원소로 읽는 길을 막는다).
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.itemRequiredKeys(subjectPrefix: String): Set<String> {
    requireItemSchema(subjectPrefix)
    return ((this["required"] as? List<String>) ?: emptyList()).toSet()
}

/**
 * 원소 스키마임을 **먼저 확인한다** — `required` 는 선언이 없어도 빈 집합이라, 이 가드가 없으면
 * 원소 스키마가 아닌 것(예: `properties` 를 잃은 칸)을 읽고도 「required 가 없다」로 조용히 지나간다.
 * 값을 쓰지 않는 호출이므로 **이름으로 뜻을 드러낸다**(수정 r5 · cr R3-5 — 앞 꼴은 데드 코드로 읽혔다).
 */
private fun Map<String, Any?>.requireItemSchema(subjectPrefix: String) {
    itemProperties(subjectPrefix)
}

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.itemProperties(subjectPrefix: String): Map<String, Any?> =
    requireNotNull(this["properties"] as? Map<String, Any?>) { "$subjectPrefix: properties 가 없다" }

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.itemPropertyDefinition(
    property: String,
    subjectPrefix: String,
): Map<String, Any?> =
    requireNotNull(itemProperties(subjectPrefix)[property] as? Map<String, Any?>) {
        "$subjectPrefix 의 $property 칸이 선언되지 않았다"
    }

/**
 * `null` 을 **어휘에 함께 싣는** 칸의 읽기(M11/11B — 타임라인의 출발 상태). 돌려주는 것은
 * `null` 을 뺀 어휘다 — 집합 등식의 반대쪽(도메인 열거)에 그 값과 맞댈 원소가 없다.
 *
 * `nullable: true` 와 열거의 `null` 원소는 **함께** 서야 한다. 하나만 있으면 선언이 실제로
 * 나가는 값과 어긋난다 — 원소가 없으면 엄격한 검증기가 나가는 `null` 을 거부하고, `nullable`
 * 이 없으면 선언이 나르지 않는 값을 어휘가 허용한다. 그래서 둘을 **함께** 요구한다.
 */
internal fun Map<String, Any?>.nullablePropertyEnum(
    schemaName: String,
    property: String,
): List<String> {
    val subject = propertySubject(schemaName, property)
    return nullableVocabularyOf(subject, propertyDefinition(schemaName, property))
}

/**
 * **질의 인자**의 닫힌 어휘(M11/11B — 건 목록의 상태 탭). 응답 스키마 쪽 [propertyEnum] 과 같은
 * fail-closed 성질을 쓴다: 인자가 하나로 선언되지 않았거나 `schema`·`enum` 이 없거나 열거가 비었
 * 거나 문자가 아니면 **던진다**. 읽기가 빈 목록을 답으로 내면 그 칸을 쓰는 집합 등식이 공허하게
 * 초록이 된다.
 *
 * **이것도 사본을 지우지는 않는다**(cr r1 LOW). 같은 모양의 `private` 사본이 여럿 있고
 * (`["parameters"]` 읽기 호출부를 찾아 센다) 이 함수는 그것들을 대신하지 않으므로 구현은 한 벌
 * 늘었다 — **공용 자리에** 두어 호출자가 자기 사본을 또 쓰지 않게 하는 것이 여기 두는 이유다
 * (v2-지침서 §5 「중복 금지」). 기존 사본을 이 자리로 모으는 것은 별 정리로 남는다(응답 쪽 어휘
 * 읽기와 같은 처지이고 evidence 의 알려진 제한에 등재돼 있다).
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.queryParameterEnum(
    path: String,
    method: String,
    name: String,
): List<String> {
    // 탐색의 세 홉도 fail-closed 다(cr r1 LOW) — 맨 캐스트는 경로·method 가 없을 때 읽을 수 없는
    // 캐스트 오류를 내고, 그 실패는 「문서가 그 자리를 잃었다」를 말해 주지 않는다. 그 세 홉은
    // **[operationOf] 한 자리**에서 온다(M17/17C — 같은 걸음을 세 함수가 적어 사본이 셋이었다).
    val operation = operationOf(path, method)
    val declaredAt = "$method $path"
    val parameter =
        requireNotNull(
            (operation["parameters"] as? List<Map<String, Any?>>)
                .orEmpty()
                .filter { it["in"] == "query" }
                .singleOrNull { it["name"] == name },
        ) { "$declaredAt 의 질의 인자 $name 이 하나로 선언되지 않았다" }
    val subject = "$declaredAt 의 질의 인자 $name"
    val schema = requireNotNull(parameter["schema"] as? Map<String, Any?>) { "$subject: schema 가 없다" }
    return declaredEnum(subject, schema).asVocabulary(subject)
}

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.propertyDefinition(
    schemaName: String,
    property: String,
): Map<String, Any?> {
    val properties = schema(schemaName)["properties"] as Map<String, Any?>
    return requireNotNull(properties[property] as? Map<String, Any?>) {
        "$schemaName 의 $property 칸이 선언되지 않았다"
    }
}

/**
 * 실패 문면의 **주체**. 응답 스키마의 칸과 질의 인자는 선언 꼴이 달라 같은 낱말로 부를 수 없다
 * (cr r1 LOW — 질의 인자를 「칸」이라고 부르면 문서에서 그 자리를 못 찾는다). 아래 읽기들은 이
 * 주체 문구를 받아 쓰고, 자기가 낱말을 고르지 않는다.
 */
private fun propertySubject(
    schemaName: String,
    property: String,
): String = "$schemaName 의 $property 칸"

private fun declaredEnum(
    subject: String,
    definition: Map<String, Any?>,
): List<*> {
    val declared =
        requireNotNull(definition["enum"] as? List<*>) {
            "$subject: enum 을 선언하지 않았다 — 닫힌 어휘가 열린 string 으로 돌아갔다"
        }
    require(declared.isNotEmpty()) { "$subject: enum 이 비었다" }
    return declared
}

// 소거 때문에 `as? List<String>` 은 비문자 열거(`enum: [1, 2]`)도 통과시킨다 — 그러면 집합
// 등식이 Int 와 String 을 비교해 읽을 수 없는 실패를 낸다(cr r0 L-3). 여기서 가른다.
private fun List<*>.asVocabulary(subject: String): List<String> =
    map { element ->
        requireNotNull(element as? String) {
            "$subject: enum 에 문자열이 아닌 값이 있다 ($element)"
        }
    }

/**
 * D-6A3-20 — `paths.<path>.<method>.responses` 의 상태
 * 코드 **키 집합**. 409·401 선언을 지우면 이 값을 쓰는 test 가 RED가
 * 된다 — HTTP 호출 없이 문서 자신만 본다.
 */
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.responseStatusCodes(
    path: String,
    method: String,
): Set<String> {
    val responses = operationOf(path, method)["responses"]
    return requireNotNull(responses as? Map<String, Any?>) { "$method $path 에 responses 가 없다" }.keys
}

/** D-6A1-30 — 값 자체가 object이거나(Map), 배열 어느 깊이에서든 object를 담으면 평탄하지 않다. */
internal fun containsNestedObject(value: Any?): Boolean =
    when (value) {
        is Map<*, *> -> true
        is List<*> -> value.any(::containsNestedObject)
        else -> false
    }
