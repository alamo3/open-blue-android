package io.github.alamo3.openblue.api

import io.github.alamo3.openblue.MemoryPrefs
import io.github.alamo3.openblue.data.SecureStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargePortOptionTest {
    private fun caps(json: String) =
        BluelinkClient(SecureStore(MemoryPrefs())).capsFrom(Json.parseToJsonElement(json).jsonObject)

    @Test fun listedCarsHaveIt() = // 2027 IONIQ 5
        assertFalse(caps("""{"vehicle":{"genType":"G3","chrgPortDoorOption":1}}""").lacksChargePort)

    @Test fun carsThatLeaveItOutDoNot() = // 2023 IONIQ 5
        assertTrue(caps("""{"vehicle":{"genType":"G3","preConditioningOption":1}}""").lacksChargePort)

    @Test fun notFetchedYetIsNotTreatedAsMissing() = assertFalse(VehicleCaps().lacksChargePort)
}
