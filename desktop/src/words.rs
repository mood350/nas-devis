//! Montant en francs CFA, en lettres, avec les centimes s'il y en a.
use crate::base::half_up;
use rust_decimal::Decimal;
use rust_decimal::prelude::ToPrimitive;

const UNITS: [&str; 17] = [
    "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize",
];
const TENS: [&str; 7] = ["", "", "vingt", "trente", "quarante", "cinquante", "soixante"];

pub fn amount(d: Decimal) -> String {
    let a = half_up(d.abs(), 2);
    let whole = a.trunc().to_u64().unwrap();
    let cents = (a.fract() * Decimal::ONE_HUNDRED).to_u64().unwrap();
    let mut s = number(whole);
    if whole > 0 && whole % 1_000_000 == 0 {
        s += " de"; // « un million de francs »
    }
    s += if whole < 2 { " franc CFA" } else { " francs CFA" };
    if cents > 0 {
        s += &format!(" et {} {}", number(cents), if cents > 1 { "centimes" } else { "centime" });
    }
    s[..1].to_uppercase() + &s[1..]
}

fn number(n: u64) -> String {
    if n == 0 {
        return UNITS[0].into();
    }
    let mut parts = vec![];
    let plural = |n: u64| if n > 1 { "s" } else { "" };
    let billions = n / 1_000_000_000; // jusqu'a 9 999 : « mille milliards » est un nombre complet
    if billions > 0 {
        parts.push(format!("{} milliard{}", number(billions), plural(billions)));
    }
    let millions = n / 1_000_000 % 1000;
    if millions > 0 {
        parts.push(format!("{} million{}", below_1000(millions, true), plural(millions)));
    }
    match n / 1000 % 1000 {
        0 => {}
        1 => parts.push("mille".into()),
        t => parts.push(format!("{} mille", below_1000(t, false))),
    }
    if n % 1000 > 0 {
        parts.push(below_1000(n % 1000, true));
    }
    parts.join(" ")
}

/// `plural` : « cents » et « quatre-vingts » prennent un s en fin de nombre, pas devant « mille ».
fn below_1000(n: u64, plural: bool) -> String {
    let (h, r) = ((n / 100) as usize, n % 100);
    let hundreds = match h {
        0 => String::new(),
        1 => "cent".into(),
        _ => format!("{} cent{}", UNITS[h], if r == 0 && plural { "s" } else { "" }),
    };
    match (h, r) {
        (_, 0) => hundreds,
        (0, _) => below_100(r, plural),
        _ => format!("{hundreds} {}", below_100(r, plural)),
    }
}

fn below_100(n: u64, plural: bool) -> String {
    let (t, u) = ((n / 10) as usize, (n % 10) as usize);
    match n {
        0..17 => UNITS[n as usize].into(),
        17..20 => format!("dix-{}", UNITS[u]),
        20..70 if u == 0 => TENS[t].into(),
        20..70 if u == 1 => format!("{} et un", TENS[t]),
        20..70 => format!("{}-{}", TENS[t], UNITS[u]),
        71 => "soixante et onze".into(),
        70..80 => format!("soixante-{}", below_100(n - 60, false)),
        80 => format!("quatre-vingt{}", if plural { "s" } else { "" }),
        _ => format!("quatre-vingt-{}", below_100(n - 80, false)),
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn amounts_in_french() {
        for (n, words) in [
            ("0", "Zéro franc CFA"),
            ("1", "Un franc CFA"),
            ("71", "Soixante et onze francs CFA"),
            ("80", "Quatre-vingts francs CFA"),
            ("80000", "Quatre-vingt mille francs CFA"),
            ("91", "Quatre-vingt-onze francs CFA"),
            ("200", "Deux cents francs CFA"),
            ("201300", "Deux cent un mille trois cents francs CFA"),
            ("1000000", "Un million de francs CFA"),
            ("2500000.05", "Deux millions cinq cent mille francs CFA et cinq centimes"),
            ("1000000000000", "Mille milliards de francs CFA"),
        ] {
            assert_eq!(super::amount(n.parse().unwrap()), words);
        }
    }
}
