package com.andik.wecker.model

import java.io.File
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.w3c.dom.Element
import org.junit.Test

class KoreanStringsTest {
    private fun root(path: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }

    private val placeholder = Regex("%(\\d+\\$)?[sd]")

    private val en = root("src/main/res/values/strings.xml")
    private val ko = root("src/main/res/values-ko/strings.xml")

    @Test fun korean_has_every_key_of_the_default_language() {
        for (tag in listOf("string", "plurals", "string-array")) {
            assertEquals(tag, en.all(tag).map { it.getAttribute("name") }.toSet(), ko.all(tag).map { it.getAttribute("name") }.toSet())
        }
    }

    @Test fun korean_keeps_placeholders_and_array_sizes() {
        val koStrings = ko.all("string").associate { it.getAttribute("name") to it.textContent }
        for (e in en.all("string")) {
            val name = e.getAttribute("name")
            if (name.startsWith("fmt_")) continue // Datumsmuster, keine Platzhalter
            assertEquals(name, placeholder.findAll(e.textContent).map { it.value }.sorted().toList(),
                placeholder.findAll(koStrings.getValue(name)).map { it.value }.sorted().toList())
        }
        val koPlurals = ko.all("plurals").associateBy { it.getAttribute("name") }
        for (e in en.all("plurals")) {
            val name = e.getAttribute("name")
            val k = koPlurals.getValue(name).all("item")
            assertTrue("$name needs an 'other' form", k.any { it.getAttribute("quantity") == "other" })
            val enOther = e.all("item").first { it.getAttribute("quantity") == "other" }.textContent
            assertEquals(name, placeholder.findAll(enOther).count(), placeholder.findAll(k.first { it.getAttribute("quantity") == "other" }.textContent).count())
        }
        val koArrays = ko.all("string-array").associateBy { it.getAttribute("name") }
        for (e in en.all("string-array")) {
            val name = e.getAttribute("name")
            assertEquals(name, e.all("item").size, koArrays.getValue(name).all("item").size)
        }
    }

    @Test fun korean_app_name() {
        assertEquals("웨이크미", ko.all("string").first { it.getAttribute("name") == "app_name" }.textContent)
    }

    @Test fun korean_texts() {
        Format.texts = XmlTexts("ko")
        val today = LocalDate.of(2026, 10, 8)
        assertEquals("10월 8일 (목)", Format.date(today))
        assertEquals("2027년 1월 4일 (월)", Format.date(LocalDate.of(2027, 1, 4), withYear = true))
        assertEquals("2일 3시간 후", Format.until(0, -(2 * 24 + 3) * 3_600_000L))
        assertEquals("9시간 30분 후", Format.until(0, -(9 * 60 + 30) * 60_000L))
        assertEquals("1분 이내", Format.until(0, 0))
        assertEquals("2주마다: 월", Format.describe(Recurrence(RepeatType.WEEKLY, interval = 2, startDate = today, weekdays = setOf(MONDAY)), today))
        assertEquals("월–금", Format.describe(Recurrence(RepeatType.WEEKLY, startDate = today,
            weekdays = setOf(MONDAY, java.time.DayOfWeek.TUESDAY, java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.THURSDAY, FRIDAY)), today))
        assertEquals("매월 첫째 및 마지막 금요일",
            Format.describe(Recurrence(RepeatType.MONTHLY_WEEKDAY, startDate = today, weekdays = setOf(FRIDAY), ordinals = setOf(LAST_ORDINAL, 1)), today))
        assertEquals("매월 마지막 날", Format.describe(Recurrence(RepeatType.MONTHLY_DAY, startDate = today, dayOfMonth = LAST_DAY), today))
        assertEquals("매년 10월 8일", Format.describe(Recurrence(RepeatType.YEARLY, startDate = today), today))
        assertEquals("한 번, 오늘", Format.describe(Recurrence(RepeatType.ONCE, startDate = today), today))
        assertEquals("매월 15일 · 12월 31일 (목)까지",
            Format.describe(Recurrence(RepeatType.MONTHLY_DAY, startDate = today, dayOfMonth = 15, endDate = LocalDate.of(2026, 12, 31)), today))
    }

    @Test fun korean_twelve_hour_clock_is_split_into_marker_and_digits() {
        Format.texts = XmlTexts("ko", is24Hour = false)
        val midnight = java.time.LocalTime.of(0, 0)
        assertEquals("오전", Format.amPm(midnight))
        assertEquals("12:00", Format.timeDigits(midnight))
        assertEquals("오후", Format.amPm(java.time.LocalTime.of(15, 5)))
        assertEquals("3:05", Format.timeDigits(java.time.LocalTime.of(15, 5)))
        Format.texts = XmlTexts("ko", is24Hour = true)
        assertEquals(null, Format.amPm(midnight))
        assertEquals("00:00", Format.timeDigits(midnight))
    }
}
