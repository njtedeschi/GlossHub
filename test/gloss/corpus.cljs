(ns gloss.corpus
  "Every text the site has, for tests that run over all of them: the test
  fixtures, the published texts, every live example on the Markdown pages
  (the Guide's and About), broken ones included, and constructed texts for
  what those don't show. Each is {:name :source :version}: the format
  version to read it as (nil for a text's own, or 1)."
  (:require [gloss.app.markdown :as md]
            [gloss.app.markdown-pages :as md-pages]
            [gloss.app.samples :as samples]
            [gloss.fixtures :as fixtures]
            [gloss.serialize :as ser]))

(def edge-cases
  "Constructed texts for what the others don't show: syllables in the
  transliteration alone and in the text too, tiers that can't be placed,
  mismatched counts, version 1's commands."
  [["syllables in the transliteration"
    "\\igt\n\\scan _ u u\n\\text Μοῦσα μοι\n\\text[translit] Mousa moi\n  \\syl[translit] Mou-sa moi"]
   ["syllables in the text and the transliteration"
    "\\igt\n\\scan ' _ u || u\n\\text Μοῦσα μοι\n  \\syl Μοῦ-σα μοι\n\\text[tl] Mousa moi\n  \\syl[tl] Mou-sa moi"]
   ["the text and the transliteration with different syllable counts"
    "\\igt\n\\text Μοῦσα μοι\n  \\syl Μοῦ-σα μοι\n\\text[tl] Mousa moi\n  \\syl[tl] Mo-u-sa moi"]
   ["a syllable shared by two words, with elision"
    "\\igt\n\\scan _ _ u u _\n\\text multum ille et\n  \\syl mul-t(um)‿il-le et"]
   ["\\scan that can't be placed"
    "\\igt\n\\scan _ u u\n\\text Mūsa mihī\n  \\syl Mū-sa mi-hī"]
   ["\\scan without \\syl" "\\igt\n\\scan _ u\n\\text Mūsa"]
   ["\\syl that doesn't spell the text" "\\igt\n\\text Mūsa mihī\n  \\syl Mū-so mi-hī"]
   ["a \\morph that doesn't spell its word"
    "\\igt\n\\text puerī rīdent\n  \\morph puer-o rīd-ent\n\\glmorph boy-NOM.PL laugh-3PL"]
   ["the two \\morph tiers disagreeing"
    "\\igt\n\\text Μοῦσα\n  \\morph Μοῦσ-α\n\\text[tl] Mousa\n  \\morph[tl] Mous=a\n\\glmorph muse-NOM"]
   ["\\morph[translit] alone"
    "\\igt\n\\text Μοῦσα\n\\text[tl] Mousa\n  \\morph[tl] Mous-a\n\\glmorph muse-NOM"]
   ["glosses that don't match the morphemes"
    "\\igt\n\\text puerī rīdent nautae\n  \\morph puer-ī rīd-ent nauta\n\\glmorph boy-NOM-PL laugh=3PL sailor.NOM-PL"]
   ["parts of speech miscounted"
    "\\igt\n\\text rīdetne puer\n  \\morph rīde-t=ne puer\n\\pos V V=N\n\\glmorph laugh-3SG=Q boy"]
   ["too few and too many entries"
    "\\igt\n\\text a b c\n\\glmorph x\n\\glword one two three four\n\\pos N {} V"]
   ["empty entries and a blank free translation"
    "\\igt\n\\text a b\n\\text[translit] {} b\n\\glword {} {}\n\\ft"]
   ["escapes everywhere"
    "\\igt\n\\text a\\*b c\\{d well-known\n  \\morph a-b c-d well-know-n\n\\glmorph x\\-y z w-PTCP-ADJ\n\\glword {a \\{b} c d"]
   ["a zero, a clitic and a joint"
    "\\igt\n\\text puer donne-moi e-mail\n  \\morph puer-\\0 donne=moi email\n\\glmorph boy-NOM.SG give.IMP=me email"]
   ["zeros typed as Ø, roots around an infix"
    "\\igt\n\\text puer sumulat\n  \\morph puer-Ø (s<um>ulat)\n\\glmorph boy-NOM.SG <AV>write"]
   ["version 1's commands, and \\row kept as written"
    "\\title V1\n\\rowname[x] Extra\n\\ex\n\\tx a b\n\\translit a b\n\\morph[text] a b\n\\row[x] p q\n\\ipa a b\n\\gl A B"]
   ["formatting across words, ruby, a link, sublines"
    "\\igt\n\\text **a b** {白|しろ}い [c d](https://example.org) + e _f_ g*h*"]
   ["sections, an empty one, notes everywhere"
    "\\title S\n\\note {a} In the header\n\\section[one] One\n\\igt 1\n\\text a b\n\\note[t] {a} {* b} Note\n\\section[two] Two\n\\section[three]\n\\igt 1\n\\text c\n\\end\n\\note {@one/1 a … b} Back"]])

(def texts
  (vec (concat
        [{:name "fixture latin" :source fixtures/latin}
         {:name "fixture hebrew" :source fixtures/hebrew}
         {:name "fixture japanese" :source fixtures/japanese}]
        (for [{:keys [slug source]} samples/published]
          {:name (str "published " slug) :source source})
        (for [p md-pages/pages
              [i {:keys [source]}] (map-indexed vector (md/examples p))]
          {:name (str (:address p) ":" i) :source source :version ser/format-version})
        (for [[name source] edge-cases] {:name name :source source}))))
