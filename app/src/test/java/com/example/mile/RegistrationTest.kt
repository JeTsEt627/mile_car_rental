package com.example.mile
import com.example.mile.domain.*
import org.junit.Test
import org.junit.Assert.*
class RegistrationTest {
 @Test fun emailValidation() {
  assertTrue(RegistrationValidation.email("name@domain.com"))
  assertTrue(RegistrationValidation.email("name@domain.ru"))
  assertFalse(RegistrationValidation.email("name@domain"))
  assertFalse(RegistrationValidation.email("name domain.ru"))
 }
 @Test fun datesAreStrict() {
  assertNotNull(RegistrationValidation.date("02/29/2000",true))
  assertNull(RegistrationValidation.date("02/29/2001",true))
  assertNull(RegistrationValidation.date("13/01/2000",true))
  assertNotNull(RegistrationValidation.date("31/12/2020",false))
  assertNull(RegistrationValidation.date("31/02/2020",false))
  assertNull(RegistrationValidation.date("01/01/2999",false))
 }
 @Test fun licenseLengthIsExact() {
  assertTrue(RegistrationValidation.license("1234567890"))
  assertFalse(RegistrationValidation.license("123456789"))
  assertFalse(RegistrationValidation.license("12345678901"))
 }
}
