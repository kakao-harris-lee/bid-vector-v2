package bidvector.adapters.qualification

import bidvector.procurement.NoticeId
import bidvector.qualification.RequirementCollection

/**
 * 주력분야가 **주제가 아닌** 자리의 저장 — 행마다 「없음」을 싣는다. 저장이 덧붙임에 기본값을 두지
 * 않는 것이 규율이고(부르는 자리마다 그 짐을 어떻게 할지 말한다), 그 규율을 test 가 우회하지 않도록
 * 길이를 여기서 **요건 행 수로** 맞춘다 — 등식 자체는 전용 test 둘이 잰다.
 */
internal fun JdbcRequirementStore.save(
    noticeId: NoticeId,
    collection: RequirementCollection,
) = save(noticeId, collection, absentMainFields(collection))

private fun absentMainFields(collection: RequirementCollection): List<String?> =
    when (collection) {
        is RequirementCollection.Collected -> List(collection.rows.size) { null }
        RequirementCollection.CollectionFailed, RequirementCollection.DataAbsent -> emptyList()
    }
