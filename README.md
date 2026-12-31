# eu.ncoreutils.ical

Tiny API for readinging ICAL files and parsing values.

## Features

<!-- Short bullet list, e.g. streaming reader, low allocation, RFC 5545 coverage, no dependencies besides kotlin-stdlib. -->

- low memory allocation
- fair RFC 5545 coverage
- no dedendencies (besides stdlib)

## Installation

Available on Maven Central. The library targets Java 11 and works on the JVM and on Android.

```kotlin
dependencies {
    implementation("eu.ncoreutils:ical:0.1.0")
}
```

## Usage

### Reading properties

The `ICalReader` avoids buffer allocation when possible, and instead passed `CharSequence`s to a user provided
implementation of the `ICalParser` (and `ICalLineParser`).

Collecting every `SUMMARY` value (property names arrive uppercased; other lines are skipped):

```kotlin
val summaries = mutableListOf<String>()

val summaryParser = object : ICalLineParser {
    override val ignoreParameters get() = true
    override fun onParameter(name: CharSequence, value: CharSequence) { }
    override fun onValue(value: CharSequence) {
        // The buffer is reused after the call: convert it, do not keep it.
        ICalValueParser.unescape(value)?.let { summaries += it }
    }
}

ICalReader.read(ics, object : ICalParser {
    override fun onProperty(name: CharSequence) =
        if (name.contentEquals("SUMMARY")) summaryParser else ICalLineParser.SKIP

    override fun onInvalid(line: CharSequence, name: String?, reason: String) { }
})

println(summaries) // [Team meeting, room 5]
```

### Parsing values

The `ICalValueParser` contains methods for parsing value with respect to RFC 5545.

If needed (e.g. platform-specific time zone handling etc.) a custom `ICalValueParser` can be constructed by passing an
implementation of `TimeZoneProvider`.

```kotlin
val start = ICalValueParser.parseDate("20261224T180000", null, "Europe/Budapest")
start.ifPresent { millis, isDateOnly -> println("$millis $isDateOnly") } // 1798131600000 false

val duration = ICalValueParser.parseDuration("PT1H30M")
if (duration.isPresent) println(duration.value) // 5400000 (milliseconds)

println(ICalValueParser.unescape("Line 1\\nLine 2\\, end")) // "Line 1", newline, "Line 2, end"
```

## Behaviour and limitations

As it was mentioned before the reader attemps to avoid memory allocation when possible. To achieve this reusable buffer
segments are passed to almost all the callbacks implemented by `ICalReader`/`ICalLineParser`. Consequently the
`CharSequence`s passed to the callbacks are only valid within the function call and should never be stored as-is.

The date/duration parsing is optimized to handle simple cases (which covers most of the real world cases) but does not
provide all the cases defined by the RFC. See documentation comments for the details.

## Contributing

Feel free to submit an improvements if they do not break the original concept: avoiding memory allocation when possible.

## License

Licensed under the [Apache License, Version 2.0](LICENSE).

Copyright 2027 Artyom Antyipin
