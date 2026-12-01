"""Writes data/numbering.json: the part of the phone number plans that the recording rules need.

The source is Google's libphonenumber data (Apache-2.0) as Android builds it in: the number
patterns of each country, and the offline geocoder's names for North American area codes. It is
read from a file already on this computer; nothing is downloaded and no emulator is started.

    python -I tools/extract-numbering-data.py <source>

<source> is an Android system image (system.img, in the SDK's system-images folder), or a jar or
zip that holds both the metadata and the geocoding data. Then rebuild the Kotlin table:

    node tools/generate-android-data.mjs --regions-only

Nothing here is typed in from memory except the names of states and provinces and their two-letter
codes. The script stops when the data says something it does not expect, rather than guessing.
"""

import hashlib
import io
import json
import mmap
import pathlib
import re
import struct
import sys
import zipfile

OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "data/numbering.json"

# Android's own copy first, then the name the library has everywhere else.
ROOTS = ("com/android/i18n/phonenumbers/", "com/google/i18n/phonenumbers/")

# Every country and territory that shares calling code 1. A new one makes an area code go unmatched,
# which the checks below report.
NORTH_AMERICA = "US AG AI AS BB BM BS CA DM DO GD GU JM KN KY LC MP MS PR SX TC TT VC VG VI".split()

# Calling codes of one-party countries whose number must be recognised before it counts as theirs.
# In each list the first region whose pattern matches the whole number wins, so the neighbours that
# share a calling code come first. Vatican mobiles cannot be told from Italian ones, and San Marino
# has its own calling code but is also reached through Italy's, by its fixed numbers.
SHARED_PLANS = {
    "39": [("SM", ("fixed",)), ("VA", ("fixed",)), ("IT", ("fixed", "mobile"))],
    "44": [(r, ("fixed", "mobile")) for r in ("GG", "JE", "IM", "GB")],
    "91": [("IN", ("fixed", "mobile"))],
    "353": [("IE", ("fixed", "mobile"))],
}

US_STATES = dict(pair.split(":") for pair in """
Alabama:AL|Alaska:AK|Arizona:AZ|Arkansas:AR|California:CA|Colorado:CO|Connecticut:CT|Delaware:DE|
District of Columbia:DC|Washington D.C.:DC|Florida:FL|Georgia:GA|Hawaii:HI|Idaho:ID|Illinois:IL|
Indiana:IN|Iowa:IA|Kansas:KS|Kentucky:KY|Louisiana:LA|Maine:ME|Maryland:MD|Massachusetts:MA|
Michigan:MI|Minnesota:MN|Mississippi:MS|Missouri:MO|Montana:MT|Nebraska:NE|Nevada:NV|
New Hampshire:NH|New Jersey:NJ|New Mexico:NM|New York:NY|North Carolina:NC|North Dakota:ND|Ohio:OH|
Oklahoma:OK|Oregon:OR|Pennsylvania:PA|Rhode Island:RI|South Carolina:SC|South Dakota:SD|
Tennessee:TN|Texas:TX|Utah:UT|Vermont:VT|Virginia:VA|Washington State:WA|West Virginia:WV|
Wisconsin:WI|Wyoming:WY
""".replace("\n", "").split("|"))

# "British Colombia" is the source's own spelling for one area code.
CA_PROVINCES = dict(pair.split(":") for pair in """
Alberta:AB|British Columbia:BC|British Colombia:BC|Manitoba:MB|New Brunswick:NB|
Newfoundland and Labrador:NL|Northwest Territories:NT|Nova Scotia:NS|Nunavut:NU|Ontario:ON|
Prince Edward Island:PE|Quebec:QC|Saskatchewan:SK|Yukon:YT
""".replace("\n", "").split("|"))


def archives(path):
    """The zip archives in [path]: the file itself, or those holding the geocoder in a disk image."""
    with path.open("rb") as handle:
        zipped = handle.read(2) == b"PK"
    if zipped:
        yield path.read_bytes()
        return
    with path.open("rb") as handle, mmap.mmap(handle.fileno(), 0, access=mmap.ACCESS_READ) as image:
        for root in ROOTS:
            # A zip's central directory entry is 46 bytes followed by the name.
            name = re.escape((root + "geocoding/data/1212_en").encode())
            for match in re.finditer(name, image):
                entry = match.start() - 46
                if image[entry:entry + 4] != b"PK\x01\x02":
                    continue
                end = image.find(b"PK\x05\x06", entry)
                size, offset, comment = struct.unpack("<IIH", image[end + 12:end + 22])
                yield image[end - size - offset:end + 22 + comment]


class Data:
    """libphonenumber's data files, which are written with Java's object streams."""

    def __init__(self, path):
        for raw in archives(path):
            try:
                archive = zipfile.ZipFile(io.BytesIO(raw))
                # Every checksum must hold: a file split up in a disk image would fail here.
                if archive.testzip() is not None:
                    continue
            except zipfile.BadZipFile:
                continue
            names = set(archive.namelist())
            for root in ROOTS:
                if root + "data/PhoneNumberMetadataProto_US" in names and root + "geocoding/data/1212_en" in names:
                    self.archive, self.root, self.names = archive, root, names
                    self.sha256 = hashlib.sha256(raw).hexdigest()
                    return
        sys.exit(f"No intact libphonenumber metadata and geocoding data found in {path}")

    def _stream(self, name):
        raw = self.archive.read(self.root + name)
        if raw[:4] != b"\xac\xed\x00\x05":
            sys.exit(f"{name} is not a Java object stream")
        out, at = bytearray(), 4
        while at < len(raw):
            if raw[at] == 0x77:
                length, at = raw[at + 1], at + 2
            elif raw[at] == 0x7A:
                length, at = struct.unpack(">I", raw[at + 1:at + 5])[0], at + 5
            else:
                sys.exit(f"{name} holds something other than plain data")
            out += raw[at:at + length]
            at += length
        return Reader(bytes(out))

    def patterns(self, region):
        """The fixed line and mobile patterns of a region's national numbers."""
        data = self._stream(f"data/PhoneNumberMetadataProto_{region}")
        if data.int() != 1:
            sys.exit(f"{region} metadata does not hold exactly one region")
        found = {}
        for kind in ("general", "fixed", "mobile", "tollFree", "premium", "shared", "personal", "voip", "pager",
                     "uan", "emergency", "voicemail", "short", "standard", "carrier", "sms", "noInternational"):
            if data.flag():
                pattern = data.text() if data.flag() else None
                for _ in range(2):  # The possible lengths, then those for local dialling.
                    for _ in range(data.int()):
                        data.int()
                if data.flag():
                    data.text()  # An example number.
                found[kind] = pattern
        if data.text() != region:
            sys.exit(f"{region} metadata was not read correctly")
        return {kind: found[kind] for kind in ("fixed", "mobile") if found.get(kind)}

    def area_codes_with_names(self):
        return sorted(
            match[1] for name in self.names
            if (match := re.fullmatch(re.escape(self.root) + r"geocoding/data/1(\d{3})_en", name))
        )

    def place_names(self, area_code):
        """The geocoder's English names for one area code, by number prefix without the leading 1."""
        data = self._stream(f"geocoding/data/1{area_code}_en")
        names = {}
        if data.flag():  # The compact form: a pool of names, and each prefix points into it.
            prefix_size, index_size = data.int(), data.int()
            for _ in range(data.int()):
                data.int()
            pool = [data.text() for _ in range(data.int())]
            for _ in range(data.int()):
                prefix = data.word(prefix_size)
                names[prefix] = pool[data.word(index_size)]
        else:
            for _ in range(data.int()):
                prefix = data.int()
                names[prefix] = data.text()
            for _ in range(data.int()):
                data.int()
        if not data.done():
            sys.exit(f"The names of area code {area_code} were not read to the end")
        return {str(prefix)[1:]: name for prefix, name in names.items()}


class Reader:
    def __init__(self, data):
        self.data = io.BytesIO(data)
        self.length = len(data)

    def _unpack(self, form, size):
        return struct.unpack(form, self.data.read(size))[0]

    def flag(self):
        return self._unpack(">?", 1)

    def int(self):
        return self._unpack(">i", 4)

    def word(self, size):
        return self._unpack(">h", 2) if size == 2 else self.int()

    def text(self):
        return self.data.read(self._unpack(">H", 2)).decode("utf-8")

    def done(self):
        return self.data.tell() == self.length


def parse(pattern):
    """A pattern as a list of alternatives, each a list of (digits or alternatives, least, most)."""
    at = 0

    def expect(condition):
        if not condition:
            sys.exit(f"A number pattern uses something this script does not read, at {at}: {pattern}")

    def alternatives():
        nonlocal at
        found = [sequence()]
        while pattern[at:at + 1] == "|":
            at += 1
            found.append(sequence())
        return found

    def sequence():
        nonlocal at
        items = []
        while at < len(pattern) and pattern[at] not in "|)":
            if pattern.startswith("(?:", at):
                at += 3
                node = alternatives()
                expect(pattern[at:at + 1] == ")")
                at += 1
            elif match := re.compile(r"\[((?:\d-\d|\d)+)\]").match(pattern, at):
                node = set()
                for first, last in re.findall(r"(\d)(?:-(\d))?", match[1]):
                    node |= {str(d) for d in range(int(first), int(last or first) + 1)}
                at = match.end()
            elif pattern.startswith("\\d", at):
                node = set("0123456789")
                at += 2
            else:
                expect(pattern[at].isdigit())
                node = {pattern[at]}
                at += 1
            least = most = 1
            if pattern[at:at + 1] == "?":
                least, at = 0, at + 1
            elif match := re.compile(r"\{(\d+)(?:,(\d+))?\}").match(pattern, at):
                least, most, at = int(match[1]), int(match[2] or match[1]), match.end()
            items.append((node, least, most))
        return items

    tree = alternatives()
    expect(at == len(pattern))
    return tree


def reach(alternatives, text, start):
    """Where a match from [start] can end in [text]. len(text) + 1 means it needs more digits."""
    ends = set()
    for items in alternatives:
        here = {start}
        for node, least, most in items:
            reached = set(here) if least == 0 else set()
            current = here
            for count in range(1, most + 1):
                step = set()
                for at in current:
                    if at >= len(text):
                        step.add(len(text) + 1)
                    elif isinstance(node, set):
                        if text[at] in node:
                            step.add(at + 1)
                    else:
                        step |= reach(node, text, at)
                current = step
                if count >= least:
                    reached |= step
            here = reached
        ends |= here
    return ends


def starts_a_number(trees, area_code):
    return any(end >= len(area_code) for tree in trees for end in reach(tree, area_code, 0))


def named_region(name, country):
    """The state or province a geocoder name gives, or None if it names neither."""
    names = US_STATES if country == "US" else CA_PROVINCES
    if name in names:
        return f"{country}-{names[name]}"
    suffix = name.rsplit(", ", 1)
    return f"{country}-{suffix[1]}" if len(suffix) == 2 and suffix[1] in names.values() else None


def north_american(data):
    countries = {}
    for region in NORTH_AMERICA:
        trees = [parse(pattern) for pattern in data.patterns(region).values()]
        for number in range(200, 1000):
            if starts_a_number(trees, str(number)):
                countries.setdefault(str(number), []).append(region)
    shared = {code: found for code, found in countries.items() if len(found) > 1}
    if shared:
        sys.exit(f"Area codes claimed by more than one country: {shared}")
    unmatched = set(data.area_codes_with_names()) - set(countries)
    if unmatched:
        sys.exit(f"Area codes with a place name but in no country's patterns: {sorted(unmatched)}")

    named = set(data.area_codes_with_names())
    area_codes, exchanges, unplaced = {}, {}, []
    for code, (country,) in sorted(countries.items()):
        area_codes[code] = country
        names = data.place_names(code) if code in named else {}
        if country not in ("US", "CA"):
            continue
        # "Nova Scotia/Prince Edward Island": more than one province, so only the country is certain.
        if country == "CA":
            provinces = set()
            for name in names.values():
                provinces |= {named_region(part, country) for part in name.split("/")}
            provinces.discard(None)
            if not provinces:
                sys.exit(f"No province named for Canadian area code {code}: {names}")
            if len(provinces) == 1:
                area_codes[code] = provinces.pop()
            continue
        if not names:
            unplaced.append(code)
            continue
        states = {prefix: named_region(name, country) for prefix, name in names.items()}
        if None in states.values():
            sys.exit(f"A name of area code {code} is not a state: {names}")
        # The name of the whole area code, or else the one state all its exchanges are in. A few
        # exchanges are across a border, and are listed on their own.
        values = list(states.values())
        main = states.get(code) or max(sorted(set(values)), key=values.count)
        others = {prefix: state for prefix, state in states.items() if state != main}
        if code not in states and len(others) * 10 > len(states):
            sys.exit(f"Area code {code} is spread over several states; decide how to read it: {states}")
        area_codes[code] = main
        exchanges.update(others)
    return area_codes, exchanges, unplaced


def shared_plans(data):
    plans = {}
    for calling_code, regions in SHARED_PLANS.items():
        plans[calling_code] = []
        for region, kinds in regions:
            found = data.patterns(region)
            patterns = [found[kind] for kind in kinds]
            for pattern in patterns:
                parse(pattern)
            joined = "|".join(f"(?:{pattern})" for pattern in dict.fromkeys(patterns))
            plans[calling_code].append({"region": region, "pattern": joined})
    return plans


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    path = pathlib.Path(sys.argv[1]).resolve()
    data = Data(path)
    area_codes, exchanges, unplaced = north_american(data)
    # Say which file it was without saying where this computer keeps it.
    parts = path.parts
    shown = "/".join(parts[parts.index("system-images"):]) if "system-images" in parts else path.name
    document = {
        "source": {
            "data": "libphonenumber metadata and offline geocoder (Google, Apache-2.0), as built into Android",
            "file": shown,
            "package": data.root.rstrip("/").replace("/", "."),
            "archiveSha256": data.sha256,
        },
        "areaCodes": area_codes,
        "areaCodesWithoutState": unplaced,
        "exchanges": exchanges,
        "sharedPlans": shared_plans(data),
    }
    OUTPUT.write_bytes((json.dumps(document, indent=2) + "\n").encode("utf-8"))
    print(f"{len(area_codes)} area codes; without a state: {unplaced or 'none'}; exchanges apart: {exchanges}")


if __name__ == "__main__":
    main()
