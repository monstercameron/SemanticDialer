// Call recording consent by region, for a participant recording their own phone call.
// INFORMATION ONLY, NOT LEGAL ADVICE, and not reviewed by a lawyer. US entries summarize the
// Reporters Committee for Freedom of the Press state guides (each page's "last updated" date is
// kept; many are years old). Other entries name their own source. Verify against current law.
// CHECKS, below, records what each entry was compared with and when.
// Columns: code, name, rule (one | all | mixed | unknown), note, source, source date.
const ROWS = [
  ["US-AL", "Alabama", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/alabama/", "October 2025"],
  ["US-AK", "Alaska", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/alaska/", "September 2019"],
  ["US-AZ", "Arizona", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/arizona/", "September 2022"],
  ["US-AR", "Arkansas", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/arkansas/", "September 2019"],
  ["US-CA", "California", "all", "Confidential calls, and any call involving a mobile or cordless phone, need everyone’s consent.", "https://www.rcfp.org/reporters-recording-guide/california/", "August 2021"],
  ["US-CO", "Colorado", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/colorado/", "July 2022"],
  ["US-CT", "Connecticut", "mixed", "Criminal law needs one party, but recording a call without everyone’s consent or a warning risks a civil claim.", "https://www.rcfp.org/reporters-recording-guide/connecticut/", "October 2019"],
  ["US-DE", "Delaware", "mixed", "Two state laws conflict. The guide advises getting everyone’s consent.", "https://www.rcfp.org/reporters-recording-guide/delaware/", "October 2019"],
  ["US-DC", "District of Columbia", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/district-of-columbia/", "October 2019"],
  ["US-FL", "Florida", "all", "Everyone on the call must consent.", "https://www.rcfp.org/reporters-recording-guide/florida/", "October 2019"],
  ["US-GA", "Georgia", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/georgia/", "May 2020"],
  ["US-HI", "Hawaii", "mixed", "One-party for phone calls. A separate privacy law about recording in private places requires everyone’s consent.", "https://www.rcfp.org/reporters-recording-guide/hawaii/", "May 2020"],
  ["US-ID", "Idaho", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/idaho/", "May 2020"],
  ["US-IL", "Illinois", "all", "Everyone must consent to recording a private call.", "https://www.rcfp.org/reporters-recording-guide/illinois/", "May 2020"],
  ["US-IN", "Indiana", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/indiana/", "August 2021"],
  ["US-IA", "Iowa", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/iowa/", "October 2021"],
  ["US-KS", "Kansas", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/kansas/", "July 2022"],
  ["US-KY", "Kentucky", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/kentucky/", "May 2020"],
  ["US-LA", "Louisiana", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/louisiana/", "May 2020"],
  ["US-ME", "Maine", "mixed", "One-party for phone calls. A separate privacy law on recording devices in private places requires consent there.", "https://www.rcfp.org/reporters-recording-guide/maine/", "May 2020"],
  ["US-MD", "Maryland", "all", "All other parties must consent.", "https://www.rcfp.org/reporters-recording-guide/maryland/", "May 2020"],
  ["US-MA", "Massachusetts", "all", "Recording without everyone knowing is a felony. A court has said consent is not needed when all are aware.", "https://www.rcfp.org/reporters-recording-guide/massachusetts/", "August 2021"],
  ["US-MI", "Michigan", "mixed", "Courts disagree on whether a participant may record without the others’ permission.", "https://www.rcfp.org/reporters-recording-guide/michigan/", "May 2020"],
  ["US-MN", "Minnesota", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/minnesota/", "May 2020"],
  ["US-MS", "Mississippi", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/mississippi/", "May 2020"],
  ["US-MO", "Missouri", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/missouri/", "May 2020"],
  ["US-MT", "Montana", "all", "All parties must know. Recording people who were given a warning is an exception to the ban.", "https://www.rcfp.org/reporters-recording-guide/montana/", "May 2020"],
  ["US-NE", "Nebraska", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/nebraska/", "May 2020"],
  ["US-NV", "Nevada", "all", "Everyone on a phone call must consent.", "https://www.rcfp.org/reporters-recording-guide/nevada/", "May 2020"],
  ["US-NH", "New Hampshire", "all", "All participants must consent.", "https://www.rcfp.org/reporters-recording-guide/new-hampshire/", "May 2020"],
  ["US-NJ", "New Jersey", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/new-jersey/", "May 2020"],
  ["US-NM", "New Mexico", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/new-mexico/", "April 2020"],
  ["US-NY", "New York", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/new-york/", "May 2020"],
  ["US-NC", "North Carolina", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/north-carolina/", "April 2020"],
  ["US-ND", "North Dakota", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/north-dakota/", "April 2020"],
  ["US-OH", "Ohio", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/ohio/", "April 2020"],
  ["US-OK", "Oklahoma", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/oklahoma/", "July 2022"],
  ["US-OR", "Oregon", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/oregon/", "October 2023"],
  ["US-PA", "Pennsylvania", "all", "All participants must consent. Courts may find consent when they knew of the recording.", "https://www.rcfp.org/reporters-recording-guide/pennsylvania/", "August 2020"],
  ["US-RI", "Rhode Island", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/rhode-island/", "April 2020"],
  ["US-SC", "South Carolina", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/south-carolina/", "April 2020"],
  ["US-SD", "South Dakota", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/south-dakota/", "April 2020"],
  ["US-TN", "Tennessee", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/tennessee/", "June 2020"],
  ["US-TX", "Texas", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/texas/", "June 2020"],
  ["US-UT", "Utah", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/utah/", "July 2022"],
  ["US-VT", "Vermont", "one", "The guide found no state phone law; it cites the federal one-party rule.", "https://www.rcfp.org/reporters-recording-guide/vermont/", "June 2020"],
  ["US-VA", "Virginia", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/virginia/", "June 2020"],
  ["US-WA", "Washington", "all", "All participants must consent. A recorded announcement can obtain it.", "https://www.rcfp.org/reporters-recording-guide/washington/", "June 2020"],
  ["US-WV", "West Virginia", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/west-virginia/", "December 2021"],
  ["US-WI", "Wisconsin", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/wisconsin/", "June 2020"],
  ["US-WY", "Wyoming", "one", "The guide says one participant’s consent is enough for a phone call.", "https://www.rcfp.org/reporters-recording-guide/wyoming/", "July 2022"],
  ["DE", "Germany", "all", "Recording another person’s non-public words without permission is a criminal offence.", "https://www.gesetze-im-internet.de/stgb/__201.html", "page read December 2026"],
  ["AU", "Australia", "mixed", "The general rule given is that calls may not be recorded. State and territory laws also apply.", "https://en.wikipedia.org/wiki/Telephone_call_recording_laws", "page read December 2026"],
  ["GB", "United Kingdom", "one", "England and Wales: a party may record for their own use. Sharing the recording is restricted.", "https://en.wikipedia.org/wiki/Telephone_call_recording_laws", "page read December 2026"],
  ["IE", "Ireland", "one", "A participant may record.", "https://revisedacts.lawreform.ie/eli/1983/act/24/section/98/revised/en/html", "page read December 2026"],
  ["IT", "Italy", "one", "A participant may record.", "https://giurcost.org/decisioni/2009/0320s-09.html", "page read December 2026"],
  ["IN", "India", "mixed", "Courts differ on whether recording a call without the other person’s consent breaches privacy.", "https://www.verdictum.in/telangana-high-court/recording-calls-without-consent-spouse-breach-privacy-article-21-1617565", "July 2026"],
  ["CA", "Canada", "unknown", "Federal criminal law accepts one participant’s consent. Other rules were not checked, so this stays unconfirmed.", "https://laws-lois.justice.gc.ca/eng/acts/C-46/section-184.html", "November 2026"],
  ["FR", "France", "all", "Recording private words needs the speaker’s consent. It is presumed if they knew, could object and did not.", "https://www.legifrance.gouv.fr/codes/article_lc/LEGIARTI000049312755", "March 2024"],
  ["ES", "Spain", "unknown", "A court has said a participant’s recording does not break communications secrecy. Not otherwise confirmed.", "https://hj.tribunalconstitucional.es/es/Resolucion/Show/367", "November 1984"],
  ["JP", "Japan", "unknown", "A court has allowed one party’s secret recording in particular circumstances. Not otherwise confirmed.", "https://www.courts.go.jp/assets/hanrei/hanrei-pdf-51220.pdf", "page read December 2026"],
  ["MX", "Mexico", "unknown", "Not confirmed. A published court draft says a participant’s hidden recording can breach privacy.", "https://www.scjn.gob.mx/sites/default/files/listas/documento_dos/2020-03/ADR-5823-2018-200304.pdf", "page read December 2026"],
  ["SG", "Singapore", "unknown", "Not confirmed.", "https://singaporelegaladvice.com/can-i-record-a-conversation-without-consent/", "January 2017"],
]

// What each entry was compared with. Notes are our own words, not the source's.
// status: confirmed  = a source that was read supports the rule listed here
//         held       = a source that was read is looser than the rule here, which the app keeps
//         unconfirmed = nothing solid enough was read; never listed as one-party
// kind:   official   = statute, ruling or regulator page read on its publisher's own site
//         copy       = the legal text or ruling read on another host
//         guide      = the Reporters Committee guide
//         secondary  = an article or encyclopedia
//         excerpt    = only search-result excerpts were seen
const READ = '2026-12-01'
const check = (kind) => (citation, url, note) => ({ kind, read: READ, citation, url, note })
const official = check('official')
const copy = check('copy')
const secondary = check('secondary')
const excerpt = check('excerpt')

// The state's row already names the guide page and its date.
const guide = (code, cites, note) => {
  const [, name, , , url, dated] = ROWS.find((row) => row[0] === code)
  return check('guide')(`Reporters Committee, Reporter’s Recording Guide: ${name} (page dated ${dated}), citing ${cites}`, url, note)
}
const wikipedia = (note) => secondary('Wikipedia, “Telephone call recording laws”', 'https://en.wikipedia.org/wiki/Telephone_call_recording_laws', note)

const confirmed = (...checks) => ({ status: 'confirmed', checks })
const held = (...checks) => ({ status: 'held', checks })
const unconfirmed = (...checks) => ({ status: 'unconfirmed', checks })

export const CHECKS = {
  'US-AL': confirmed(guide('US-AL', 'Ala. Code § 13A-11-31', 'One participant’s consent is enough.')),
  'US-AK': confirmed(guide('US-AK', 'Alaska Stat. § 42.20.310', 'One participant’s consent is enough; a state case limits the ban to outsiders.')),
  'US-AZ': confirmed(
    official('Ariz. Rev. Stat. § 13-3005', 'https://www.azleg.gov/ars/13/03005.htm', 'A participant is outside the ban; an outsider needs a sender’s or receiver’s consent.'),
    guide('US-AZ', '§ 13-3005', 'A participant may record.')),
  'US-AR': confirmed(guide('US-AR', 'Ark. Code § 5-60-120', 'One participant’s consent is enough.')),
  'US-CA': confirmed(guide('US-CA', 'Cal. Penal Code §§ 632, 632.7', 'Confidential calls, and mobile or cordless calls, need everyone’s consent.')),
  'US-CO': confirmed(guide('US-CO', 'Colo. Rev. Stat. § 18-9-303', 'One participant’s consent is enough.')),
  'US-CT': confirmed(guide('US-CT', 'Conn. Gen. Stat. §§ 53a-187, -189, 52-570d', 'One party for the crime; civil liability without everyone’s consent or a warning.')),
  'US-DE': confirmed(
    official('Del. Code tit. 11, § 1335(a)(4)', 'https://delcode.delaware.gov/title11/c005/sc07/index.html', 'The privacy law requires every party’s consent.'),
    guide('US-DE', 'tit. 11, §§ 1335(a)(4), 2402(c)(4)', 'The wiretap law accepts one party, so the two conflict.')),
  'US-DC': confirmed(
    official('D.C. Code § 23-542(b)(3)', 'https://code.dccouncil.gov/us/dc/council/code/sections/23-542', 'A party, or someone with one party’s consent, may record, unless for a wrongful purpose.'),
    guide('US-DC', '§ 23-542', 'One party is enough.')),
  'US-FL': confirmed(
    official('Fla. Stat. § 934.03(2)(d)', 'https://www.leg.state.fl.us/statutes/index.cfm?App_mode=Display_Statute&URL=0900-0999/0934/Sections/0934.03.html', 'A private person needs every party’s prior consent.'),
    guide('US-FL', '§ 934.03', 'Everyone must consent.')),
  'US-GA': confirmed(guide('US-GA', 'Ga. Code §§ 16-11-62, -66', 'One participant’s consent is enough for calls.')),
  'US-HI': confirmed(guide('US-HI', 'Haw. Rev. Stat. § 803-42', 'One party for calls; a separate private-place law generally needs everyone’s consent.')),
  'US-ID': confirmed(
    official('Idaho Code § 18-6702(2)(d)', 'https://legislature.idaho.gov/statutesrules/idstat/title18/t18ch67/sect18-6702/', 'One party’s prior consent is enough, unless for a crime.'),
    guide('US-ID', '§ 18-6702', 'One party is enough.')),
  'US-IL': confirmed(guide('US-IL', '720 ILCS 5/14-2', 'Private calls need everyone’s consent.')),
  'US-IN': confirmed(guide('US-IN', 'Ind. Code §§ 35-31.5-2-176, 35-33.5-5-5', 'One participant’s consent is enough.')),
  'US-IA': confirmed(
    official('Iowa Code 2026 § 808B.2(2)(c)', 'https://www.legis.iowa.gov/docs/code/808B.2.pdf', 'A party, or someone with one party’s consent, may record, unless for a wrongful purpose.'),
    guide('US-IA', '§§ 808B.2, 727.8', 'One party is enough.')),
  'US-KS': confirmed(
    official('Kan. Stat. § 21-6101(a)(1)', 'https://www.ksrevisor.gov/statutes/chapters/ch21/021_061_0001.html', 'The offence needs the lack of a sender’s or receiver’s consent.'),
    guide('US-KS', '§ 21-6101', 'One party is enough.')),
  'US-KY': confirmed(guide('US-KY', 'Ky. Rev. Stat. § 526.010', 'One participant’s consent is enough.')),
  'US-LA': confirmed(guide('US-LA', 'La. Rev. Stat. §§ 15:1302, 15:1303', 'One participant’s consent is enough.')),
  'US-ME': held(
    official('Me. Rev. Stat. tit. 15, § 709(4)', 'https://legislature.maine.gov/statutes/15/title15sec709.html', 'The sender, the receiver and anyone they authorize do not intercept a call.'),
    official('Me. Rev. Stat. tit. 17-A, § 511(1)', 'https://legislature.maine.gov/statutes/17-A/title17-Asec511.html', 'Recording devices in a private place need consent; no exception for participants is stated.'),
    guide('US-ME', 'tit. 15, § 710; tit. 17-A, § 511', 'One party for calls. Listed as disputed here, as Hawaii is, because of the private-place law.')),
  'US-MD': confirmed(
    official('Md. Code, Cts. & Jud. Proc. § 10-402(c)(3)', 'https://mgaleg.maryland.gov/mgawebsite/Laws/StatuteText?article=gcj&section=10-402&enactments=false', 'Every party must have consented.'),
    guide('US-MD', '§ 10-402', 'All other parties must consent.')),
  'US-MA': confirmed(
    official('Mass. Gen. Laws ch. 272, § 99(B)(4)', 'https://malegislature.gov/Laws/GeneralLaws/PartIV/TitleI/Chapter272/Section99', 'Secret recording is interception unless every party authorized it.'),
    guide('US-MA', 'ch. 272, § 99', 'A court has said the law reaches only secret recording.')),
  'US-MI': confirmed(
    official('Mich. Comp. Laws § 750.539c', 'https://www.legislature.mi.gov/Laws/MCL?objectName=mcl-750-539c', 'Eavesdropping on a private conversation needs every party’s consent.'),
    guide('US-MI', '§ 750.539c', 'Some courts let a participant record; the question is not settled.')),
  'US-MN': confirmed(
    official('Minn. Stat. § 626A.02(2)(d)', 'https://www.revisor.mn.gov/statutes/cite/626A.02', 'A party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-MN', '§ 626A.02', 'One party is enough.')),
  'US-MS': confirmed(guide('US-MS', 'Miss. Code § 41-29-531', 'One participant’s consent is enough.')),
  'US-MO': confirmed(
    official('Mo. Rev. Stat. § 542.402.2(3)', 'https://revisor.mo.gov/main/OneSection.aspx?section=542.402', 'For wire calls a party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-MO', '§ 542.402', 'Courts have not settled calls between two wireless devices.')),
  'US-MT': confirmed(
    official('Mont. Code § 45-8-213', 'https://mca.legmt.gov/bills/mca/title_0450/chapter_0080/part_0020/section_0130/0450-0080-0020-0130.html', 'Hidden recording needs everyone’s knowledge; warned people are an exception.'),
    guide('US-MT', '§ 45-8-213', 'All parties must know.')),
  'US-NE': confirmed(
    official('Neb. Rev. Stat. § 86-290(2)(c)', 'https://nebraskalegislature.gov/laws/statutes.php?statute=86-290', 'One party’s prior consent is enough, unless for a wrongful purpose.'),
    guide('US-NE', '§ 86-290', 'One party is enough.')),
  'US-NV': confirmed(
    official('Nev. Rev. Stat. § 200.620(1)', 'https://www.leg.state.nv.us/NRS/NRS-200.html', 'One party’s consent counts only together with an emergency.'),
    guide('US-NV', '§ 200.620', 'Everyone on a phone call must consent.')),
  'US-NH': confirmed(
    official('N.H. Rev. Stat. § 570-A:2', 'https://gc.nh.gov/rsa/html/LVIII/570-A/570-A-2.htm', 'Interception needs every party’s consent.'),
    guide('US-NH', '§ 570-A:2', 'Consent can be implied from knowing.')),
  'US-NJ': confirmed(guide('US-NJ', 'N.J. Stat. §§ 2A:156A-3, -4', 'One participant’s consent is enough.')),
  'US-NM': confirmed(guide('US-NM', 'N.M. Stat. § 30-12-1', 'One party for landlines; the guide doubts that wireless calls are covered at all.')),
  'US-NY': confirmed(
    official('N.Y. Penal Law § 250.00', 'https://www.nysenate.gov/legislation/laws/PEN/250.00', 'Wiretapping means recording without the consent of either the sender or the receiver.'),
    guide('US-NY', '§§ 250.00, 250.05', 'One party is enough.')),
  'US-NC': confirmed(
    official('N.C. Gen. Stat. § 15A-287(a)', 'https://www.ncleg.gov/EnactedLegislation/Statutes/HTML/BySection/Chapter_15A/GS_15A-287.html', 'The offence needs the lack of at least one party’s consent.'),
    guide('US-NC', '§ 15A-287', 'One party is enough.')),
  'US-ND': confirmed(guide('US-ND', 'N.D. Cent. Code §§ 12.1-15-02, -04', 'One party is enough; the guide doubts that wireless calls are covered at all.')),
  'US-OH': confirmed(
    official('Ohio Rev. Code § 2933.52(B)(4)', 'https://codes.ohio.gov/ohio-revised-code/section-2933.52', 'A party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-OH', '§ 2933.52', 'One party is enough.')),
  'US-OK': confirmed(guide('US-OK', 'Okla. Stat. tit. 13, § 176.4', 'One participant’s consent is enough.')),
  'US-OR': confirmed(
    official('Or. Rev. Stat. § 165.540(1)(a)', 'https://www.oregonlegislature.gov/bills_laws/ors/ors165.html', 'For telecommunications one participant’s consent is enough.'),
    guide('US-OR', '§ 165.540', 'One party for phone calls.')),
  'US-PA': confirmed(guide('US-PA', '18 Pa. Cons. Stat. §§ 5703, 5704(4)', 'Everyone must consent; courts may find it where they knew.')),
  'US-RI': confirmed(
    official('R.I. Gen. Laws § 11-35-21', 'https://webserver.rilegislature.gov/Statutes/TITLE11/11-35/11-35-21.htm', 'A party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-RI', '§ 11-35-21', 'One party is enough.')),
  'US-SC': confirmed(
    official('S.C. Code § 17-30-30(C)', 'https://www.scstatehouse.gov/code/t17c030.php', 'One party’s prior consent is enough for a private person.'),
    guide('US-SC', '§ 17-30-30', 'One party is enough.')),
  'US-SD': confirmed(
    official('S.D. Codified Laws § 23A-35A-20', 'https://sdlegislature.gov/api/Statutes/23A-35A-20.html', 'The offence needs the lack of a sender’s or receiver’s consent.'),
    guide('US-SD', '§ 23A-35A-20', 'One party is enough.')),
  'US-TN': confirmed(guide('US-TN', 'Tenn. Code §§ 39-13-601, 40-6-303', 'One participant’s consent is enough.')),
  'US-TX': confirmed(
    official('Tex. Penal Code § 16.02(c)(4)', 'https://tcss.legis.texas.gov/resources/PE/htm/PE.16.htm', 'One party’s prior consent is enough, unless for an unlawful act.'),
    guide('US-TX', '§ 16.02', 'One party is enough.')),
  'US-UT': confirmed(
    official('Utah Code § 77-23a-4(7)(b)', 'https://le.utah.gov/xcode/Title77/Chapter23A/C77-23a-S4_1800010118000101.html', 'A party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-UT', '§ 77-23a-4', 'One party is enough.')),
  'US-VT': confirmed(
    copy('18 U.S.C. § 2511(2)(d), read at Cornell’s Legal Information Institute', 'https://www.law.cornell.edu/uscode/text/18/2511', 'Federal law accepts one party’s consent, unless for a crime or tort.'),
    guide('US-VT', '18 U.S.C. § 2511', 'The guide cites no state statute on calls.')),
  'US-VA': confirmed(
    official('Va. Code § 19.2-62(B)(2)', 'https://law.lis.virginia.gov/vacode/title19.2/chapter6/section19.2-62/', 'A party, or one party’s consent, is enough.'),
    guide('US-VA', '§ 19.2-62', 'One party is enough.')),
  'US-WA': confirmed(
    official('Wash. Rev. Code § 9.73.030(1)(a)', 'https://app.leg.wa.gov/RCW/default.aspx?cite=9.73.030', 'A private call needs every participant’s consent.'),
    guide('US-WA', '§ 9.73.030', 'An announcement to everyone can obtain it.')),
  'US-WV': confirmed(
    official('W. Va. Code § 62-1D-3(e)', 'https://code.wvlegislature.gov/62-1D-3/', 'One party’s prior consent is enough, unless for a wrongful purpose.'),
    guide('US-WV', '§ 62-1D-3', 'One party is enough.')),
  'US-WI': confirmed(
    official('Wis. Stat. § 968.31(2)(c)', 'https://docs.legis.wisconsin.gov/statutes/statutes/968/31', 'A party, or one party’s consent, is enough, unless for a wrongful purpose.'),
    guide('US-WI', '§ 968.31', 'One party is enough.')),
  'US-WY': confirmed(guide('US-WY', 'Wyo. Stat. § 7-3-702', 'One participant’s consent is enough.')),
  DE: confirmed(
    official('Strafgesetzbuch § 201', 'https://www.gesetze-im-internet.de/stgb/__201.html', 'Recording another’s non-public words without authority is an offence.')),
  AU: unconfirmed(
    wikipedia('Gives a general rule against recording, with Queensland letting a party record.'),
    official('Telecommunications (Interception and Access) Act 1979', 'https://www.legislation.gov.au/C2004A02124/latest/text', 'Only the contents list was read, not the sections on interception.'),
    excerpt('ALRC Report 123, surveillance devices', 'https://www.alrc.gov.au/wp-content/uploads/2019/08/fr123_14._surveillance_devices.pdf', 'Queensland, Victoria and the Northern Territory let a participant record; others do not.')),
  GB: confirmed(
    official('Investigatory Powers Act 2016, s. 4', 'https://www.legislation.gov.uk/ukpga/2016/25/section/4', 'Interception means making content available to someone other than the sender or recipient.'),
    wikipedia('A party may record for their own use; sharing is restricted. It cites the earlier 2000 Act.')),
  IE: confirmed(
    official('Postal and Telecommunications Services Act 1983, s. 98 (revised)', 'https://revisedacts.lawreform.ie/eli/1983/act/24/section/98/revised/en/html', 'Recording is not interception where the sender or the recipient consents.')),
  IT: confirmed(
    copy('Corte costituzionale 320/2009, recounting Cass. Sez. Un. 36747/2003', 'https://giurcost.org/decisioni/2009/0320s-09.html', 'A participant’s recording is evidence, not interception.'),
    wikipedia('The Court of Cassation accepts a participant’s recording as evidence.')),
  IN: unconfirmed(
    secondary('Verdictum on H v. W, Telangana High Court (reported 12 July 2026)', 'https://www.verdictum.in/telangana-high-court/recording-calls-without-consent-spouse-breach-privacy-article-21-1617565', 'Recording a spouse’s calls without consent was held to breach privacy.'),
    excerpt('Vibhor Garg v. Neha, 2025 INSC 829', 'https://www.mondaq.com/india/divorce/1735032/secretly-recorded-phone-calls-between-spouses-are-admissible-as-evidence-in-divorce-proceedings-supreme-court', 'The Supreme Court admitted such recordings as evidence between spouses.'),
    wikipedia('No specific law; a participant may record, but a privacy claim is possible.')),
  CA: held(
    official('Criminal Code, ss. 183.1 and 184(2)(a)', 'https://laws-lois.justice.gc.ca/eng/acts/C-46/section-184.html', 'The consent of any one sender or intended recipient is enough. Looser than listed here.')),
  FR: confirmed(
    official('Code pénal, art. 226-1', 'https://www.legifrance.gouv.fr/codes/article_lc/LEGIARTI000049312755', 'Recording private words without consent is an offence; consent is presumed if informed and unopposed.')),
  ES: held(
    official('Tribunal Constitucional, STC 114/1984', 'https://hj.tribunalconstitucional.es/es/Resolucion/Show/367', 'A participant’s recording does not breach communications secrecy; spreading it may breach privacy. Looser than listed here.')),
  JP: held(
    official('Supreme Court of Japan, decision in courts.go.jp file 51220', 'https://www.courts.go.jp/assets/hanrei/hanrei-pdf-51220.pdf', 'One party’s unannounced recording, kept as evidence of suspected fraud, was not unlawful. Looser than listed here.')),
  MX: unconfirmed(
    official('SCJN, published draft in amparo directo en revisión 5823/2018', 'https://www.scjn.gob.mx/sites/default/files/listas/documento_dos/2020-03/ADR-5823-2018-200304.pdf', 'The constitution’s ban is aimed at outsiders, but a participant’s hidden recording can breach privacy. A draft, not checked against the final ruling.')),
  SG: unconfirmed(
    secondary('SingaporeLegalAdvice, “Can I record a conversation without consent?” (2017)', 'https://singaporelegaladvice.com/can-i-record-a-conversation-without-consent/', 'An individual may record, with a risk of a confidence claim. No statute or official page was read.')),
}

export const REGIONS = Object.fromEntries(ROWS.map(([code, name, rule, note, source, dated]) =>
  [code, { code, name, rule, note, source, dated }]))
