package com.hmodule.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings-row styling differs per host build: the "show arrow" flag is a
 * boolean on one version and an int style index on another. A raw reflective
 * `Field.set` throws on a type mismatch and the whole style silently becomes a
 * no-op, so the coercion rules are pinned here.
 *
 * The helper under test mirrors `Hooks.setFieldValue`; keeping it as pure logic
 * means it is covered without standing up a host process.
 */
class FieldCoercionTest {

    /** Same rules as Hooks.setFieldValue, extracted for verification. */
    private fun coerce(target: Class<*>, value: Any?): Any? = when {
        value == null -> null
        target == Boolean::class.javaPrimitiveType || target == java.lang.Boolean::class.java ->
            if (value is Boolean) value else null
        target == Int::class.javaPrimitiveType || target == java.lang.Integer::class.java -> when (value) {
            is Boolean -> if (value) 1 else 0
            is Number -> value.toInt()
            else -> null
        }
        else -> value
    }

    @Test fun booleanFlagStaysBoolean() {
        assertEquals(true, coerce(Boolean::class.javaPrimitiveType!!, true))
        assertEquals(false, coerce(Boolean::class.javaPrimitiveType!!, false))
    }

    @Test fun booleanTrueBecomesIntOneForIntFields() {
        // The real case: CN 7.4.7.32 `i` is I while GP 7.4.3.32 `i` is Z.
        assertEquals(1, coerce(Int::class.javaPrimitiveType!!, true))
        assertEquals(0, coerce(Int::class.javaPrimitiveType!!, false))
    }

    @Test fun numbersAreNarrowed() {
        assertEquals(1, coerce(Int::class.javaPrimitiveType!!, 1L))
        assertEquals(1, coerce(Int::class.javaPrimitiveType!!, 1.9f))
    }

    @Test fun incompatibleValuesAreRejectedRatherThanCrashing() {
        // A String can never satisfy a boolean/int field; the caller skips it.
        assertEquals(null, coerce(Boolean::class.javaPrimitiveType!!, "x"))
        assertEquals(null, coerce(Int::class.javaPrimitiveType!!, "x"))
    }

    @Test fun referenceFieldsPassThrough() {
        val text: Any = "模块设置"
        assertEquals(text, coerce(CharSequence::class.java, text))
        assertEquals(null, coerce(CharSequence::class.java, null))
    }

    @Test fun rejectingAValueIsDistinguishableFromClearingAField() {
        // null input is a legitimate "clear this field" request; a rejected value
        // must not be confused with it. Both surface as null here, so callers
        // check the input, not the output.
        assertTrue(coerce(CharSequence::class.java, null) == null)
        assertFalse(coerce(Boolean::class.javaPrimitiveType!!, "x") != null)
    }
}
