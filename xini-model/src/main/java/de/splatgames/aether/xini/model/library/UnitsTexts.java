/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.model.library;

import org.jetbrains.annotations.NotNull;

/**
 * Carries library texts of the module {@code units}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UnitsTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private UnitsTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:units/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.units
#![stable(version = "1.1")]
//! Quantity types for lengths, masses, data rates and ratios.
//!
//! Begin with `Length` for distances and sizes of things, `Mass` for weights, `DataRate` and `ByteRate` for the speed
//! of a line, and `Ratio` for shares in percent.
//!
//! A file uses the module with the line `#include 'xini:units'` and names a type with its path, as in
//! `uplink: xini.units::DataRate = 250Mbps`. The module is part of XINI: it is never read from the disk, and a file or
//! a host cannot change it.
//!
//! Every type counts whole numbers of its smallest unit in a [long], and every factor is a whole number of it, so
//! values of one type compare and add exactly, also between metric and imperial units. Two types never mix: `1m + 1kg`
//! is an error, and so is a number without a unit.
//!
//! Every type and unit here arrived with language version 1.1.
//!
//! @author Erik Pförtner
""";
    }

    /**
     * Returns the text of {@code xini:units/length}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String lengthText() {
        return """
#xini 1.1
#module xini.units
//! Lengths, from nanometres to miles.
//!
//! @author Erik Pförtner

/// A length, such as the width of a page, the reach of a sensor or the run of a cable.
///
/// Every value is a whole number of nanometres, so metric and imperial units mix exactly: `1inch` is `25.4mm` and `1ft`
/// is `30.48cm`. The base type is [long], which reaches a little over 9 million kilometres. A length can be negative.
///
/// The inch is `inch` and not `in`, because `in` is a word of scripts.
///
/// ```
/// #xini 1.1
/// #include 'xini:units'
///
/// [printer]
/// width: xini.units::Length = 210mm
/// height: xini.units::Length = 297mm
/// margin: xini.units::Length = 0.5inch
/// ```
pub unit Length {
    /// One nanometre, the base unit.
    nm = 1,
    /// One micrometre, 1,000 nanometres.
    um = 1000nm,
    /// One millimetre, 1,000 micrometres.
    mm = 1000um,
    /// One centimetre, 10 millimetres.
    cm = 10mm,
    /// One metre, 1,000 millimetres.
    m = 1000mm,
    /// One kilometre, 1,000 metres.
    km = 1000m,
    /// One inch, exactly 25.4 millimetres.
    inch = 25400000nm,
    /// One foot, 12 inches.
    ft = 12inch,
    /// One yard, 3 feet.
    yd = 3ft,
    /// One mile, 1,760 yards or 1,609.344 metres.
    mi = 1760yd
}
""";
    }

    /**
     * Returns the text of {@code xini:units/mass}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String massText() {
        return """
#xini 1.1
#module xini.units
//! Masses, from micrograms to tonnes.
//!
//! @author Erik Pförtner

/// A mass, such as the weight of a parcel, the load of a shelf or the dose of an ingredient.
///
/// Every value is a whole number of micrograms. The base type is [long], which reaches a little over 9 million tonnes.
/// A mass can be negative.
///
/// The pound is exact, 453.59237 grams. There is no ounce, because one ounce is no whole number of micrograms.
///
/// ```
/// #xini 1.1
/// #include 'xini:units'
///
/// [shipping]
/// max_parcel: xini.units::Mass = 31.5kg
/// letter_limit: xini.units::Mass = 500g
/// ```
pub unit Mass {
    /// One microgram, the base unit.
    ug = 1,
    /// One milligram, 1,000 micrograms.
    mg = 1000ug,
    /// One gram, 1,000 milligrams.
    g = 1000mg,
    /// One kilogram, 1,000 grams.
    kg = 1000g,
    /// One tonne, 1,000 kilograms.
    t = 1000kg,
    /// One pound, exactly 453.59237 grams.
    lb = 453592370ug
}
""";
    }

    /**
     * Returns the text of {@code xini:units/rate}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String rateText() {
        return """
#xini 1.1
#module xini.units
//! Data rates, in bits and in bytes per second.
//!
//! @author Erik Pförtner

/// The speed of a line in bits per second, as a network contract or a modem states it.
///
/// Every value is a whole number of bits per second. The units grow in steps of 1000: `1Mbps` is 1,000,000 bits per
/// second. The base type is [long]. For bytes per second use `ByteRate`; the two do not mix, and `1Bps` is not `1bps`.
///
/// ```
/// #xini 1.1
/// #include 'xini:units'
///
/// [network]
/// uplink: xini.units::DataRate = 250Mbps
/// downlink: xini.units::DataRate = 1Gbps
/// ```
pub unit DataRate {
    /// One bit per second, the base unit.
    bps = 1,
    /// One kilobit per second, 1,000 bits per second.
    kbps = 1000bps,
    /// One megabit per second, 1,000 kilobits per second.
    Mbps = 1000kbps,
    /// One gigabit per second, 1,000 megabits per second.
    Gbps = 1000Mbps,
    /// One terabit per second, 1,000 gigabits per second.
    Tbps = 1000Gbps
}

/// A rate of transfer in bytes per second, as a download or a disk reports it.
///
/// Every value is a whole number of bytes per second. The units grow in steps of 1000: `1MBps` is 1,000,000 bytes per
/// second. The base type is [long]. For bits per second use `DataRate`; the two do not mix.
///
/// ```
/// #xini 1.1
/// #include 'xini:units'
///
/// [backup]
/// throttle: xini.units::ByteRate = 20MBps
/// ```
pub unit ByteRate {
    /// One byte per second, the base unit.
    Bps = 1,
    /// One kilobyte per second, 1,000 bytes per second.
    kBps = 1000Bps,
    /// One megabyte per second, 1,000 kilobytes per second.
    MBps = 1000kBps,
    /// One gigabyte per second, 1,000 megabytes per second.
    GBps = 1000MBps,
    /// One terabyte per second, 1,000 gigabytes per second.
    TBps = 1000GBps
}
""";
    }

    /**
     * Returns the text of {@code xini:units/ratio}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String ratioText() {
        return """
#xini 1.1
#module xini.units
//! Ratios, in percent and in basis points.
//!
//! @author Erik Pförtner

/// A share or a change, such as a discount, a growth or the load of a machine.
///
/// Every value is a whole number of basis points, the hundredth of a percent: `12.5pct` is `1250bp`. The base type is
/// [long], and a ratio has no bounds: `150pct` and `-20pct` are ratios.
///
/// ```
/// #xini 1.1
/// #include 'xini:units'
///
/// [pricing]
/// discount: xini.units::Ratio = 12.5pct
/// fee: xini.units::Ratio = 30bp
/// ```
pub unit Ratio {
    /// One basis point, the base unit, which is a hundredth of a percent.
    bp = 1,
    /// One percent, 100 basis points.
    pct = 100bp
}
""";
    }

    // @formatter:on
}
