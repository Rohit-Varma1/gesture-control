package com.rohitvarma.gesturecontrol

import org.junit.Assert.assertEquals
import org.junit.Test

class PairedBluetoothDeviceTest {
    @Test
    fun duplicateEarbudEndpointsCollapseToNineDevices() {
        val buds2 = PairedBluetoothDevice("Sam's Buds X", "00:00:00:00:00:01", 1, true, true)
        val buds4 = PairedBluetoothDevice("Studio Buds 4", "00:00:00:00:00:03", 2, true, true)
        val independent = listOf(
            "Blue Speaker", "Headset (A1B2)", "Fitness Band", "Watch A1B2",
            "Sam's Earbuds", "My Car 42", "sam’s Earphones",
        ).mapIndexed { index, name -> PairedBluetoothDevice(name, "independent:$index") }
        val records = independent + listOf(
            PairedBluetoothDevice(buds2.name, "00:00:00:00:00:02", 1),
            PairedBluetoothDevice(buds4.name, "00:00:00:00:00:04", 2),
            buds2,
            buds4,
        )

        val displayed = groupPairedBluetoothDevices(records)

        assertEquals(9, displayed.size)
        assertEquals(buds2.address, displayed.single { it.leAudioGroupId == 1 }.address)
        assertEquals(listOf(buds2.address, "00:00:00:00:00:02"), displayed.single { it.leAudioGroupId == 1 }.members)
        assertEquals(buds4.address, displayed.single { it.leAudioGroupId == 2 }.address)
        assertEquals(displayed, groupPairedBluetoothDevices(records.reversed()))
    }

    @Test
    fun twoSetsWithTheSameNameRemainSeparateWhenTheirGroupsDiffer() {
        val records = listOf(
            PairedBluetoothDevice("Galaxy Buds", "first-left", 1),
            PairedBluetoothDevice("Galaxy Buds", "first-right", 1),
            PairedBluetoothDevice("Galaxy Buds", "second-left", 2),
            PairedBluetoothDevice("Galaxy Buds", "second-right", 2),
        )

        assertEquals(2, groupPairedBluetoothDevices(records).size)
    }

    @Test
    fun unavailableOrInvalidGroupsNeverMergeDistinctAddressesWithTheSameName() {
        val records = listOf(
            PairedBluetoothDevice("Headphones", "one"),
            PairedBluetoothDevice("Headphones", "two"),
            PairedBluetoothDevice("Headphones", "three", -1),
            PairedBluetoothDevice("Headphones", "four", -1),
        )

        assertEquals(4, groupPairedBluetoothDevices(records).size)
    }

    @Test
    fun missingAudioUuidsStillPreferTheDualModeMemberOverItsLeOnlyCompanion() {
        val leOnly = PairedBluetoothDevice("Buds", "01", 0)
        val dualMode = PairedBluetoothDevice("Buds", "02", 0, supportsClassic = true)

        assertEquals(listOf("02"), groupPairedBluetoothDevices(listOf(leOnly, dualMode)).map { it.address })
    }

    @Test
    fun aGroupWithOnlyLeMembersStillHasOneStableRow() {
        val left = PairedBluetoothDevice("Buds", "01", 3)
        val right = PairedBluetoothDevice("Buds", "02", 3)

        assertEquals(listOf("01"), groupPairedBluetoothDevices(listOf(right, left)).map { it.address })
    }

    @Test
    fun repeatedRecordsForOneAddressDoNotAddAnotherRow() {
        val device = PairedBluetoothDevice("Headphones", "01")

        assertEquals(listOf(device), groupPairedBluetoothDevices(listOf(device, device)))
    }

    @Test
    fun anLeCompanionFoldsIntoItsDualModeRecordWhenAndroidGivesNoGroup() {
        // When Android reports no LE Audio group for either record.
        val dual = PairedBluetoothDevice("Sam's Buds X", "00:01", supportsA2dp = true, supportsClassic = true)
        val leOnly = PairedBluetoothDevice("Sam's Buds X", "00:02", leAudio = true)
        val others = listOf(PairedBluetoothDevice("Car Audio", "M1", supportsA2dp = true, supportsClassic = true))

        val shown = groupPairedBluetoothDevices(others + leOnly + dual)

        assertEquals(listOf("Car Audio", "Sam's Buds X"), shown.map { it.name })
        assertEquals(listOf("00:01", "00:02"), shown.single { it.address == "00:01" }.members)
        assertEquals(shown, groupPairedBluetoothDevices((others + leOnly + dual).reversed()))
    }

    @Test
    fun anLeOnlyRecordWithoutLeAudioOrWithoutAnAudioPartnerKeepsItsRow() {
        val watch = PairedBluetoothDevice("Fitbit", "F1")
        val lonelyLe = PairedBluetoothDevice("Buds", "B1", leAudio = true)
        val notAudio = PairedBluetoothDevice("Buds", "B2", supportsClassic = true)

        assertEquals(3, groupPairedBluetoothDevices(listOf(watch, lonelyLe, notAudio)).size)
    }

    @Test
    fun anLeCompanionNeverFoldsWhenTwoAudioSetsShareItsName() {
        val first = PairedBluetoothDevice("Galaxy Buds", "D1", supportsA2dp = true, supportsClassic = true)
        val second = PairedBluetoothDevice("Galaxy Buds", "D2", supportsA2dp = true, supportsClassic = true)
        val leOnly = PairedBluetoothDevice("Galaxy Buds", "L1", leAudio = true)

        assertEquals(3, groupPairedBluetoothDevices(listOf(first, second, leOnly)).size)
    }

    @Test
    fun namesDifferingOnlyInCaseOrSpacesDoNotFold() {
        val dual = PairedBluetoothDevice("Buds", "D1", supportsA2dp = true, supportsClassic = true)
        val leOnly = PairedBluetoothDevice("buds ", "L1", leAudio = true)

        assertEquals(2, groupPairedBluetoothDevices(listOf(dual, leOnly)).size)
    }

    @Test
    fun anLeCompanionInAnotherKnownGroupNeverFolds() {
        val dual = PairedBluetoothDevice("Buds", "D1", 1, supportsA2dp = true, supportsClassic = true)
        val leOnly = PairedBluetoothDevice("Buds", "L1", 2, leAudio = true)

        assertEquals(2, groupPairedBluetoothDevices(listOf(dual, leOnly)).size)
    }
}
