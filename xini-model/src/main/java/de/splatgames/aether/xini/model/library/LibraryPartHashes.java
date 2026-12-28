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
import org.jetbrains.annotations.Unmodifiable;

import java.util.Map;

/**
 * Lists the SHA-256 hash of every part. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryPartHashes {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryPartHashes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the hash of every part by the identity of the part.
     *
     * @return the hashes, one for each part of {@link LibraryTexts#parts()}
     */
    @NotNull
    static @Unmodifiable Map<String, String> hashes() {
        // @formatter:off
        return Map.ofEntries(
                Map.entry("xini:checks/module",
                        "73d6be3ef78c237a388327d5bcf26c64ae4ef1e3b7481e5c975e3415820ee954"),
                Map.entry("xini:checks/rules",
                        "4c93f6f2780c89773fbb6104ff1fcfe03db3f8b799ee4c22b979544304bd9493"),
                Map.entry("xini:clock/module",
                        "11151c9749c02d1d02c65c0d0f0c7fbb1ddfcb12c8bff690b657c1c0108adcc2"),
                Map.entry("xini:clock/time",
                        "fb0f9d3d7feb3783588769dc709d3686981b196a7bedfab106c1e54f42db5452"),
                Map.entry("xini:env/module",
                        "33e5e0f4c3487ab0ef94ed1a4bf8a24d83a0f7ac0a5338b6594fc1e0b7abc306"),
                Map.entry("xini:env/variables",
                        "7e9944e2ddb15a07a194b6cd096ddf783eb744e5e213b446e0cafe48adc56929"),
                Map.entry("xini:prelude/module",
                        "35e3cba12f541377bf13f80560c0ee53a0dcca3a6d1d7ec5e5c04ba3ed70bf22"),
                Map.entry("xini:prelude/collections/list",
                        "880a7f2ccef44cb1f5562243d4ca90111fbb03c2fddcbcbaf6c0912f3e47d4e3"),
                Map.entry("xini:prelude/collections/map",
                        "e45bba61baefca63aa0b6f9c09348ab9a272a1927edf2c8f26546db6f345cd7e"),
                Map.entry("xini:prelude/config/section",
                        "95534ab3742a0ccbe666bb6c445e08c6b0ac3a8d1025373d1070762e3f61d140"),
                Map.entry("xini:prelude/config/value",
                        "061369f9934dadbe6d22659301932d5374db34cbe846a23e94089e9808459d99"),
                Map.entry("xini:prelude/core/any",
                        "39741fcc9cc466c9d83cafa3f9be9354f1a5985c06e97153934f595ea9f505c9"),
                Map.entry("xini:prelude/core/assertions",
                        "8a2a1c21604571a938d6c194c9f93b5221e9bc5a435bd224e30eb1437e84dabb"),
                Map.entry("xini:prelude/core/boolean",
                        "9243d1ca79fc8398f00cde66879c28926822319a558fa32964ad413dbb648aba"),
                Map.entry("xini:prelude/core/comparison",
                        "eab086af9ea256e4d17ab4478157572c746c441fb2fa55caa17c7b37d6eb9e0c"),
                Map.entry("xini:prelude/core/display",
                        "72caf94dde7a3d0efc7786635518495f0b0b14c6e9d992a9b43abd4047163cbc"),
                Map.entry("xini:prelude/core/never",
                        "f3e2902d6b1434d212655ce97ee5503114b845f577236d6a9688a3c4e318a32e"),
                Map.entry("xini:prelude/numeric/big",
                        "6b09302becae31f590b40189a39fc9881d45f45a55fb24f9732e4a3b1168338d"),
                Map.entry("xini:prelude/numeric/conversion",
                        "a9d18a611ef62615d9b4f5a135eef1c78b615d21026639f6fd5c98b7b54dec79"),
                Map.entry("xini:prelude/numeric/float",
                        "3f4513c7ca2669b8f645fb29d9279ef3699735b79e2ea9d9c7fc472d50eaf877"),
                Map.entry("xini:prelude/numeric/integer",
                        "27a377c6bd002a65b3e339e2a72f9a0df6ea710f169878f20ddd3428b5615fd6"),
                Map.entry("xini:prelude/outcome/option",
                        "51d1ee51f30f6de56a35d61f8801486544701e8bd8523eb0c4f919c1ee8a5900"),
                Map.entry("xini:prelude/outcome/result",
                        "e16bf00f04dcf0d49819a98f61ef170a33126842bd170edbd2af7709d4b3bb3d"),
                Map.entry("xini:prelude/quantity/duration",
                        "e5668eca664cb8151c2c648f8829502c46c35184bb344bac85dca42b92231827"),
                Map.entry("xini:prelude/quantity/quantity",
                        "53f37473540ab3d62218724a2d7bd37fb561cd2c0ac4d0387bc0865bdf4f423a"),
                Map.entry("xini:prelude/quantity/size",
                        "afb9dfa31b36da514fc4cdb1440b5c0d9c87e7b0404744c1361a77db1274ede4"),
                Map.entry("xini:prelude/temporal/date",
                        "dbbea273e6d03626f0e0caa96bea9cfa0354fa292c97ef7bceb38d00948ec7d0"),
                Map.entry("xini:prelude/temporal/datetime",
                        "6620f36b378b43cb90438a5a392bf9d159582d363e0e4b4a22fa24cd1bdb55b4"),
                Map.entry("xini:prelude/temporal/offsetdatetime",
                        "4b0ec5a0e774e7e5b911a633b04261e70f1af24e96cc8c9543ab926069f70562"),
                Map.entry("xini:prelude/temporal/period",
                        "d89fb9238c53a684dab7f56098ed3298a274eeec09818f626e603921c7fe1522"),
                Map.entry("xini:prelude/temporal/time",
                        "0dcf9f177a579d56e942ed46a55aaf8ac5d2040456c95b616444cc7531989517"),
                Map.entry("xini:prelude/text/char",
                        "0cb529ab652bd52851f5f4f87f460cc6f1887105ee723f2c566cbb25fd924262"),
                Map.entry("xini:prelude/text/path",
                        "3efeef460c0ddacec22ba97fb999fd627c2f1f61e857a6e178b5ad10075271dc"),
                Map.entry("xini:prelude/text/string",
                        "9ceaf0a8e564c24a868f549b024641aa266f9674c8d023e1d137f4650b361f04"),
                Map.entry("xini:prelude/text/uri",
                        "0261fc8182e547a931c7c1e950f996921725e301dc7b4d28beeaab6db72cbdcd"),
                Map.entry("xini:random/module",
                        "1bd3ee3b667727c65f2bde5d40a6d87752aeaca1d7ae3acb28f7c84036087cef"),
                Map.entry("xini:random/numbers",
                        "577af72d48303b028efcc45cbfa33af8686450c6962c03b0d801be08c1677c2e"),
                Map.entry("xini:units/module",
                        "0d2810bb7df926abe3f9d8bc27d2a685ed1ba08199d9e355a4753ec616de867a"),
                Map.entry("xini:units/length",
                        "ee8dc707745f0780d47e20c3353804df086a060727cb456bae1c356fe24f11d7"),
                Map.entry("xini:units/mass",
                        "775daccbcc58d190a6d6d1aa2fceb7c7dc8fba0b6e231337447f4f3fdeaef6b5"),
                Map.entry("xini:units/rate",
                        "96bd3d2981f084192c4cefb95fc368fbfa63496faad7e0c91de0492cd843c190"),
                Map.entry("xini:units/ratio",
                        "7f062e2680699acda56b5fa06d854543c57dd219840e1869413a97d40294470e"));
        // @formatter:on
    }
}
