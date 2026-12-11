/**
 * ISO 3166-1 alpha-2 → ISO 4217 currency mapping for EARTHPULSE location intelligence.
 *
 * This mapping is deliberately explicit and reviewable. It is never inferred from
 * language, city name, or proximity. Multi-currency countries return every verified
 * legal-tender currency, with the first entry treated as the primary display currency.
 *
 * Last reviewed: 2026-12 (includes Bulgaria's 2026 euro adoption, the 2025 Caribbean
 * guilder replacement, SLE, and ZWG).
 */

import type { CountryCurrencyDto, CurrencyDefinitionDto } from "@/lib/api";

export class InvalidCountryCodeError extends Error {
  constructor(message = "A valid ISO 3166-1 alpha-2 country code is required.") {
    super(message);
    this.name = "InvalidCountryCodeError";
  }
}

export class InvalidCurrencyCodeError extends Error {
  constructor(message = "A valid ISO 4217 three-letter currency code is required.") {
    super(message);
    this.name = "InvalidCurrencyCodeError";
  }
}

interface CurrencyDefinition {
  name: string;
  symbol: string;
}

export const CURRENCIES: Record<string, CurrencyDefinition> = {
  AED: { name: "UAE Dirham", symbol: "د.إ" },
  AFN: { name: "Afghan Afghani", symbol: "؋" },
  ALL: { name: "Albanian Lek", symbol: "L" },
  AMD: { name: "Armenian Dram", symbol: "֏" },
  AOA: { name: "Angolan Kwanza", symbol: "Kz" },
  ARS: { name: "Argentine Peso", symbol: "$" },
  AUD: { name: "Australian Dollar", symbol: "A$" },
  AWG: { name: "Aruban Florin", symbol: "ƒ" },
  AZN: { name: "Azerbaijani Manat", symbol: "₼" },
  BAM: { name: "Bosnia-Herzegovina Convertible Mark", symbol: "KM" },
  BBD: { name: "Barbadian Dollar", symbol: "Bds$" },
  BDT: { name: "Bangladeshi Taka", symbol: "৳" },
  BHD: { name: "Bahraini Dinar", symbol: "د.ب" },
  BIF: { name: "Burundian Franc", symbol: "FBu" },
  BMD: { name: "Bermudian Dollar", symbol: "BD$" },
  BND: { name: "Brunei Dollar", symbol: "B$" },
  BOB: { name: "Bolivian Boliviano", symbol: "Bs." },
  BRL: { name: "Brazilian Real", symbol: "R$" },
  BSD: { name: "Bahamian Dollar", symbol: "B$" },
  BTN: { name: "Bhutanese Ngultrum", symbol: "Nu." },
  BWP: { name: "Botswana Pula", symbol: "P" },
  BYN: { name: "Belarusian Ruble", symbol: "Br" },
  BZD: { name: "Belize Dollar", symbol: "BZ$" },
  CAD: { name: "Canadian Dollar", symbol: "C$" },
  CDF: { name: "Congolese Franc", symbol: "FC" },
  CHF: { name: "Swiss Franc", symbol: "CHF" },
  CLP: { name: "Chilean Peso", symbol: "CLP$" },
  CNY: { name: "Chinese Yuan", symbol: "¥" },
  COP: { name: "Colombian Peso", symbol: "COL$" },
  CRC: { name: "Costa Rican Colón", symbol: "₡" },
  CUP: { name: "Cuban Peso", symbol: "$" },
  CVE: { name: "Cape Verdean Escudo", symbol: "Esc" },
  CZK: { name: "Czech Koruna", symbol: "Kč" },
  DJF: { name: "Djiboutian Franc", symbol: "Fdj" },
  DKK: { name: "Danish Krone", symbol: "kr" },
  DOP: { name: "Dominican Peso", symbol: "RD$" },
  DZD: { name: "Algerian Dinar", symbol: "د.ج" },
  EGP: { name: "Egyptian Pound", symbol: "E£" },
  ERN: { name: "Eritrean Nakfa", symbol: "Nfk" },
  ETB: { name: "Ethiopian Birr", symbol: "Br" },
  EUR: { name: "Euro", symbol: "€" },
  FJD: { name: "Fijian Dollar", symbol: "FJ$" },
  FKP: { name: "Falkland Islands Pound", symbol: "£" },
  GBP: { name: "British Pound", symbol: "£" },
  GEL: { name: "Georgian Lari", symbol: "₾" },
  GHS: { name: "Ghanaian Cedi", symbol: "₵" },
  GIP: { name: "Gibraltar Pound", symbol: "£" },
  GMD: { name: "Gambian Dalasi", symbol: "D" },
  GNF: { name: "Guinean Franc", symbol: "FG" },
  GTQ: { name: "Guatemalan Quetzal", symbol: "Q" },
  GYD: { name: "Guyanese Dollar", symbol: "G$" },
  HKD: { name: "Hong Kong Dollar", symbol: "HK$" },
  HNL: { name: "Honduran Lempira", symbol: "L" },
  HTG: { name: "Haitian Gourde", symbol: "G" },
  HUF: { name: "Hungarian Forint", symbol: "Ft" },
  IDR: { name: "Indonesian Rupiah", symbol: "Rp" },
  ILS: { name: "Israeli New Shekel", symbol: "₪" },
  INR: { name: "Indian Rupee", symbol: "₹" },
  IQD: { name: "Iraqi Dinar", symbol: "ع.د" },
  IRR: { name: "Iranian Rial", symbol: "﷼" },
  ISK: { name: "Icelandic Króna", symbol: "kr" },
  JMD: { name: "Jamaican Dollar", symbol: "J$" },
  JOD: { name: "Jordanian Dinar", symbol: "د.ا" },
  JPY: { name: "Japanese Yen", symbol: "¥" },
  KES: { name: "Kenyan Shilling", symbol: "KSh" },
  KGS: { name: "Kyrgyzstani Som", symbol: "с" },
  KHR: { name: "Cambodian Riel", symbol: "៛" },
  KMF: { name: "Comorian Franc", symbol: "CF" },
  KPW: { name: "North Korean Won", symbol: "₩" },
  KRW: { name: "South Korean Won", symbol: "₩" },
  KWD: { name: "Kuwaiti Dinar", symbol: "د.ك" },
  KYD: { name: "Cayman Islands Dollar", symbol: "CI$" },
  KZT: { name: "Kazakhstani Tenge", symbol: "₸" },
  LAK: { name: "Lao Kip", symbol: "₭" },
  LBP: { name: "Lebanese Pound", symbol: "ل.ل" },
  LKR: { name: "Sri Lankan Rupee", symbol: "Rs" },
  LRD: { name: "Liberian Dollar", symbol: "L$" },
  LSL: { name: "Lesotho Loti", symbol: "L" },
  LYD: { name: "Libyan Dinar", symbol: "ل.د" },
  MAD: { name: "Moroccan Dirham", symbol: "د.م." },
  MDL: { name: "Moldovan Leu", symbol: "L" },
  MGA: { name: "Malagasy Ariary", symbol: "Ar" },
  MKD: { name: "Macedonian Denar", symbol: "ден" },
  MMK: { name: "Myanmar Kyat", symbol: "K" },
  MNT: { name: "Mongolian Tögrög", symbol: "₮" },
  MOP: { name: "Macanese Pataca", symbol: "MOP$" },
  MRU: { name: "Mauritanian Ouguiya", symbol: "UM" },
  MUR: { name: "Mauritian Rupee", symbol: "₨" },
  MVR: { name: "Maldivian Rufiyaa", symbol: "Rf" },
  MWK: { name: "Malawian Kwacha", symbol: "MK" },
  MXN: { name: "Mexican Peso", symbol: "MX$" },
  MYR: { name: "Malaysian Ringgit", symbol: "RM" },
  MZN: { name: "Mozambican Metical", symbol: "MT" },
  NAD: { name: "Namibian Dollar", symbol: "N$" },
  NGN: { name: "Nigerian Naira", symbol: "₦" },
  NIO: { name: "Nicaraguan Córdoba", symbol: "C$" },
  NOK: { name: "Norwegian Krone", symbol: "kr" },
  NPR: { name: "Nepalese Rupee", symbol: "रू" },
  NZD: { name: "New Zealand Dollar", symbol: "NZ$" },
  OMR: { name: "Omani Rial", symbol: "ر.ع." },
  PAB: { name: "Panamanian Balboa", symbol: "B/." },
  PEN: { name: "Peruvian Sol", symbol: "S/" },
  PGK: { name: "Papua New Guinean Kina", symbol: "K" },
  PHP: { name: "Philippine Peso", symbol: "₱" },
  PKR: { name: "Pakistani Rupee", symbol: "₨" },
  PLN: { name: "Polish Złoty", symbol: "zł" },
  PYG: { name: "Paraguayan Guaraní", symbol: "₲" },
  QAR: { name: "Qatari Riyal", symbol: "ر.ق" },
  RON: { name: "Romanian Leu", symbol: "lei" },
  RSD: { name: "Serbian Dinar", symbol: "дин" },
  RUB: { name: "Russian Ruble", symbol: "₽" },
  RWF: { name: "Rwandan Franc", symbol: "FRw" },
  SAR: { name: "Saudi Riyal", symbol: "ر.س" },
  SBD: { name: "Solomon Islands Dollar", symbol: "SI$" },
  SCR: { name: "Seychellois Rupee", symbol: "₨" },
  SDG: { name: "Sudanese Pound", symbol: "ج.س." },
  SEK: { name: "Swedish Krona", symbol: "kr" },
  SGD: { name: "Singapore Dollar", symbol: "S$" },
  SHP: { name: "Saint Helena Pound", symbol: "£" },
  SLE: { name: "Sierra Leonean Leone", symbol: "Le" },
  SOS: { name: "Somali Shilling", symbol: "Sh" },
  SRD: { name: "Surinamese Dollar", symbol: "Sr$" },
  SSP: { name: "South Sudanese Pound", symbol: "£" },
  STN: { name: "São Tomé and Príncipe Dobra", symbol: "Db" },
  SYP: { name: "Syrian Pound", symbol: "£S" },
  SZL: { name: "Eswatini Lilangeni", symbol: "E" },
  THB: { name: "Thai Baht", symbol: "฿" },
  TJS: { name: "Tajikistani Somoni", symbol: "SM" },
  TMT: { name: "Turkmenistani Manat", symbol: "m" },
  TND: { name: "Tunisian Dinar", symbol: "د.ت" },
  TOP: { name: "Tongan Paʻanga", symbol: "T$" },
  TRY: { name: "Turkish Lira", symbol: "₺" },
  TTD: { name: "Trinidad and Tobago Dollar", symbol: "TT$" },
  TWD: { name: "New Taiwan Dollar", symbol: "NT$" },
  TZS: { name: "Tanzanian Shilling", symbol: "TSh" },
  UAH: { name: "Ukrainian Hryvnia", symbol: "₴" },
  UGX: { name: "Ugandan Shilling", symbol: "USh" },
  USD: { name: "United States Dollar", symbol: "$" },
  UYU: { name: "Uruguayan Peso", symbol: "$U" },
  UZS: { name: "Uzbekistani Som", symbol: "soʻm" },
  VES: { name: "Venezuelan Bolívar Soberano", symbol: "Bs." },
  VND: { name: "Vietnamese Đồng", symbol: "₫" },
  VUV: { name: "Vanuatu Vatu", symbol: "VT" },
  WST: { name: "Samoan Tālā", symbol: "WS$" },
  XAF: { name: "Central African CFA Franc", symbol: "FCFA" },
  XCD: { name: "East Caribbean Dollar", symbol: "EC$" },
  XCG: { name: "Caribbean Guilder", symbol: "ƒ" },
  XOF: { name: "West African CFA Franc", symbol: "CFA" },
  XPF: { name: "CFP Franc", symbol: "₣" },
  YER: { name: "Yemeni Rial", symbol: "﷼" },
  ZAR: { name: "South African Rand", symbol: "R" },
  ZMW: { name: "Zambian Kwacha", symbol: "ZK" },
  ZWG: { name: "Zimbabwe Gold", symbol: "ZiG" },
};

/**
 * ISO 3166-1 alpha-2 → ISO 4217 currency code(s).
 * The first code is the primary display currency. Multiple entries mean multiple
 * verified legal-tender currencies; the UI labels the country as multi-currency.
 */
export const COUNTRY_CURRENCIES: Record<string, readonly string[]> = {
  AD: ["EUR"],
  AE: ["AED"],
  AF: ["AFN"],
  AG: ["XCD"],
  AI: ["XCD"],
  AL: ["ALL"],
  AM: ["AMD"],
  AO: ["AOA"],
  AQ: [], // No official currency; research stations use home currencies.
  AR: ["ARS"],
  AS: ["USD"],
  AT: ["EUR"],
  AU: ["AUD"],
  AW: ["AWG"],
  AX: ["EUR"],
  AZ: ["AZN"],
  BA: ["BAM"],
  BB: ["BBD"],
  BD: ["BDT"],
  BE: ["EUR"],
  BF: ["XOF"],
  BG: ["EUR"], // Bulgaria adopted the euro on 1 January 2026.
  BH: ["BHD"],
  BI: ["BIF"],
  BJ: ["XOF"],
  BL: ["EUR"],
  BM: ["BMD"],
  BN: ["BND"],
  BO: ["BOB"],
  BQ: ["USD"],
  BR: ["BRL"],
  BS: ["BSD"],
  BT: ["BTN", "INR"],
  BV: ["NOK"],
  BW: ["BWP"],
  BY: ["BYN"],
  BZ: ["BZD"],
  CA: ["CAD"],
  CC: ["AUD"],
  CD: ["CDF"],
  CF: ["XAF"],
  CG: ["XAF"],
  CH: ["CHF"],
  CI: ["XOF"],
  CK: ["NZD"],
  CL: ["CLP"],
  CM: ["XAF"],
  CN: ["CNY"],
  CO: ["COP"],
  CR: ["CRC"],
  CU: ["CUP"],
  CV: ["CVE"],
  CW: ["XCG"], // Caribbean guilder replaced ANG in 2025.
  CX: ["AUD"],
  CY: ["EUR"],
  CZ: ["CZK"],
  DE: ["EUR"],
  DJ: ["DJF"],
  DK: ["DKK"],
  DM: ["XCD"],
  DO: ["DOP"],
  DZ: ["DZD"],
  EC: ["USD"],
  EE: ["EUR"],
  EG: ["EGP"],
  EH: ["MAD"],
  ER: ["ERN"],
  ES: ["EUR"],
  ET: ["ETB"],
  FI: ["EUR"],
  FJ: ["FJD"],
  FK: ["FKP"],
  FM: ["USD"],
  FO: ["DKK"],
  FR: ["EUR"],
  GA: ["XAF"],
  GB: ["GBP"],
  GD: ["XCD"],
  GE: ["GEL"],
  GF: ["EUR"],
  GG: ["GBP"],
  GH: ["GHS"],
  GI: ["GIP"],
  GL: ["DKK"],
  GM: ["GMD"],
  GN: ["GNF"],
  GP: ["EUR"],
  GQ: ["XAF"],
  GR: ["EUR"],
  GS: ["FKP"],
  GT: ["GTQ"],
  GU: ["USD"],
  GW: ["XOF"],
  GY: ["GYD"],
  HK: ["HKD"],
  HM: ["AUD"],
  HN: ["HNL"],
  HR: ["EUR"],
  HT: ["HTG"],
  HU: ["HUF"],
  ID: ["IDR"],
  IE: ["EUR"],
  IL: ["ILS"],
  IM: ["GBP"],
  IN: ["INR"],
  IO: ["USD"],
  IQ: ["IQD"],
  IR: ["IRR"],
  IS: ["ISK"],
  IT: ["EUR"],
  JE: ["GBP"],
  JM: ["JMD"],
  JO: ["JOD"],
  JP: ["JPY"],
  KE: ["KES"],
  KG: ["KGS"],
  KH: ["KHR"],
  KI: ["AUD"],
  KM: ["KMF"],
  KN: ["XCD"],
  KP: ["KPW"],
  KR: ["KRW"],
  KW: ["KWD"],
  KY: ["KYD"],
  KZ: ["KZT"],
  LA: ["LAK"],
  LB: ["LBP"],
  LC: ["XCD"],
  LI: ["CHF"],
  LK: ["LKR"],
  LR: ["LRD"],
  LS: ["LSL", "ZAR"],
  LT: ["EUR"],
  LU: ["EUR"],
  LV: ["EUR"],
  LY: ["LYD"],
  MA: ["MAD"],
  MC: ["EUR"],
  MD: ["MDL"],
  ME: ["EUR"],
  MF: ["EUR"],
  MG: ["MGA"],
  MH: ["USD"],
  MK: ["MKD"],
  ML: ["XOF"],
  MM: ["MMK"],
  MN: ["MNT"],
  MO: ["MOP"],
  MP: ["USD"],
  MQ: ["EUR"],
  MR: ["MRU"],
  MS: ["XCD"],
  MT: ["EUR"],
  MU: ["MUR"],
  MV: ["MVR"],
  MW: ["MWK"],
  MX: ["MXN"],
  MY: ["MYR"],
  MZ: ["MZN"],
  NA: ["NAD", "ZAR"],
  NC: ["XPF"],
  NE: ["XOF"],
  NF: ["AUD"],
  NG: ["NGN"],
  NI: ["NIO"],
  NL: ["EUR"],
  NO: ["NOK"],
  NP: ["NPR"],
  NR: ["AUD"],
  NU: ["NZD"],
  NZ: ["NZD"],
  OM: ["OMR"],
  PA: ["PAB", "USD"],
  PE: ["PEN"],
  PF: ["XPF"],
  PG: ["PGK"],
  PH: ["PHP"],
  PK: ["PKR"],
  PL: ["PLN"],
  PM: ["EUR"],
  PN: ["NZD"],
  PR: ["USD"],
  PS: ["ILS", "JOD", "EGP"],
  PT: ["EUR"],
  PW: ["USD"],
  PY: ["PYG"],
  QA: ["QAR"],
  RE: ["EUR"],
  RO: ["RON"],
  RS: ["RSD"],
  RU: ["RUB"],
  RW: ["RWF"],
  SA: ["SAR"],
  SB: ["SBD"],
  SC: ["SCR"],
  SD: ["SDG"],
  SE: ["SEK"],
  SG: ["SGD"],
  SH: ["SHP"],
  SI: ["EUR"],
  SJ: ["NOK"],
  SK: ["EUR"],
  SL: ["SLE"],
  SM: ["EUR"],
  SN: ["XOF"],
  SO: ["SOS"],
  SR: ["SRD"],
  SS: ["SSP"],
  ST: ["STN"],
  SV: ["USD"],
  SX: ["XCG"], // Caribbean guilder replaced ANG in 2025.
  SY: ["SYP"],
  SZ: ["SZL"],
  TC: ["USD"],
  TD: ["XAF"],
  TF: ["EUR"],
  TG: ["XOF"],
  TH: ["THB"],
  TJ: ["TJS"],
  TK: ["NZD"],
  TL: ["USD"],
  TM: ["TMT"],
  TN: ["TND"],
  TO: ["TOP"],
  TR: ["TRY"],
  TT: ["TTD"],
  TV: ["AUD"],
  TW: ["TWD"],
  TZ: ["TZS"],
  UA: ["UAH"],
  UG: ["UGX"],
  UM: ["USD"],
  US: ["USD"],
  UY: ["UYU"],
  UZ: ["UZS"],
  VA: ["EUR"],
  VC: ["XCD"],
  VE: ["VES"],
  VG: ["USD"],
  VI: ["USD"],
  VN: ["VND"],
  VU: ["VUV"],
  WF: ["XPF"],
  WS: ["WST"],
  XK: ["EUR"], // Kosovo uses the euro; XK is a user-assigned code.
  YE: ["YER"],
  YT: ["EUR"],
  ZA: ["ZAR"],
  ZM: ["ZMW"],
  ZW: ["ZWG", "USD"],
};

const COUNTRY_NOTES: Record<string, string> = {
  AQ: "Antarctica has no official currency; research stations use their home currencies.",
  BT: "Bhutanese ngultrum and Indian rupee are both legal tender.",
  CU: "The convertible peso (CUC) was withdrawn in 2021; the Cuban peso (CUP) is the sole official currency.",
  CW: "The Caribbean guilder (XCG) replaced the Netherlands Antillean guilder (ANG) in 2025.",
  EH: "Disputed territory; the Moroccan dirham is used in Moroccan-administered areas.",
  LS: "Lesotho loti and South African rand are both legal tender.",
  NA: "Namibian dollar and South African rand both circulate; the Namibian dollar is pegged to the rand.",
  PA: "Panamanian balboa and US dollar both circulate; the balboa is pegged to the US dollar.",
  PS: "The Israeli new shekel circulates widely; Jordanian dinar and Egyptian pound are also used in some areas.",
  SX: "The Caribbean guilder (XCG) replaced the Netherlands Antillean guilder (ANG) in 2025.",
  XK: "Kosovo uses the euro unilaterally; XK is not an officially assigned ISO 3166-1 code.",
  ZW: "Zimbabwe Gold (ZWG) is the official currency; foreign currencies remain legal tender under the 2024–2030 multicurrency regime.",
};

const COUNTRY_NAME_OVERRIDES: Record<string, string> = {
  XK: "Kosovo",
};

export function normalizeCountryCode(input: string | null | undefined): string {
  const code = (input ?? "").trim().toUpperCase();
  if (!/^[A-Z]{2}$/.test(code)) {
    throw new InvalidCountryCodeError();
  }
  return code;
}

export function normalizeCurrencyCode(input: string | null | undefined): string {
  const code = (input ?? "").trim().toUpperCase();
  if (!/^[A-Z]{3}$/.test(code)) {
    throw new InvalidCurrencyCodeError();
  }
  return code;
}

export function getFlagEmoji(countryCode: string): string | null {
  const code = countryCode.trim().toUpperCase();
  if (!/^[A-Z]{2}$/.test(code)) return null;
  const codePoints = [...code].map(
    (char) => 0x1f1e6 + (char.charCodeAt(0) - 65)
  );
  return String.fromCodePoint(...codePoints);
}

export function getCountryName(countryCode: string): string | null {
  const code = countryCode.trim().toUpperCase();
  const override = COUNTRY_NAME_OVERRIDES[code];
  if (override) return override;
  try {
    const displayNames = new Intl.DisplayNames(["en"], { type: "region" });
    const name = displayNames.of(code);
    if (name && name !== code && name !== "Unknown Region") {
      return name;
    }
  } catch {
    // Intl.DisplayNames may be unavailable in minimal ICU builds.
  }
  return null;
}

export function getCurrencyDefinition(currencyCode: string): CurrencyDefinitionDto {
  const code = currencyCode.trim().toUpperCase();
  const known = CURRENCIES[code];
  if (known) {
    return { code, name: known.name, symbol: known.symbol };
  }
  let name = code;
  try {
    const displayNames = new Intl.DisplayNames(["en"], { type: "currency" });
    name = displayNames.of(code) ?? code;
  } catch {
    // Fall back to the ISO code.
  }
  return { code, name, symbol: code };
}

export function isKnownCountry(countryCode: string): boolean {
  return /^[A-Z]{2}$/.test(countryCode.toUpperCase()) &&
    Object.prototype.hasOwnProperty.call(COUNTRY_CURRENCIES, countryCode.toUpperCase());
}

export function resolveCountryCurrency(countryCodeInput: string): CountryCurrencyDto {
  const countryCode = normalizeCountryCode(countryCodeInput);
  const countryName = getCountryName(countryCode);
  const flag = getFlagEmoji(countryCode);
  const codes = COUNTRY_CURRENCIES[countryCode];
  const note = COUNTRY_NOTES[countryCode] ?? null;

  if (!codes || codes.length === 0) {
    return {
      status: "UNSUPPORTED_COUNTRY",
      countryCode,
      countryName,
      flag,
      currencies: [],
      primaryCurrency: null,
      ambiguous: false,
      note:
        note ??
        "No verified ISO 4217 currency is mapped for this territory. No rate is inferred.",
      provider: "EARTHPULSE ISO 3166-1 / ISO 4217 mapping",
    };
  }

  const currencies = codes.map(getCurrencyDefinition);
  return {
    status: "OK",
    countryCode,
    countryName,
    flag,
    currencies,
    primaryCurrency: currencies[0] ?? null,
    ambiguous: currencies.length > 1,
    note,
    provider: "EARTHPULSE ISO 3166-1 / ISO 4217 mapping",
  };
}
