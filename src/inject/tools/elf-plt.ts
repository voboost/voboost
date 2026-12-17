import type { SymbolRow, PltIdentity, VersionBinding } from "./check-elf-imports.ts";

// Deliberately narrow: ELF64 LE, Android AArch64 PIE, lld's ordinary lazy
// binding layout. A new linker layout needs a decoder, not a text fallback.
function requireElf(ok: unknown, detail: string): asserts ok {
    if (!ok) throw new Error(`ELF PLT: ${detail}`);
}
const hex = (value: number) => value.toString(16);
const sign = (value: number, bits: number) => (value << (32 - bits)) >> (32 - bits);
const unique = <T>(items: T[], name: string): T => {
    requireElf(items.length === 1, `missing or ambiguous ${name}`);
    return items[0];
};

export function verifyPlt(bytes: Buffer, listing: string, imports: SymbolRow[], needed: string[]): { pltSites: PltIdentity; bindings: VersionBinding[] } {
    const u16 = (p: number) => bytes.readUInt16LE(p);
    const u32 = (p: number) => bytes.readUInt32LE(p);
    const u64 = (p: number) => {
        const value = Number(bytes.readBigUInt64LE(p));
        requireElf(Number.isSafeInteger(value), "integer overflow");
        return value;
    };
    const range = (off: number, size: number) => requireElf(off >= 0 && size >= 0 && off + size <= bytes.length, "file range");
    requireElf(bytes.subarray(0, 7).toString("hex") === "7f454c46020101" && u16(16) === 3 && u16(18) === 183 &&
        u32(20) === 1 && u16(52) === 64 && u16(54) === 56 && u16(58) === 64, "not ELF64 LE AArch64 DYN");
    const programs = Array.from({ length: u16(56) }, (_, i) => {
        const p = u64(32) + 56 * i;
        const off = u64(p + 8), addr = u64(p + 16), size = u64(p + 32), mem = u64(p + 40);
        range(off, size);
        requireElf(size <= mem && Number.isSafeInteger(addr + mem), "segment size");
        return { type: u32(p), flags: u32(p + 4), off, addr, size, mem };
    });
    const loads = programs.filter((s) => s.type === 1).sort((a, b) => a.addr - b.addr);
    for (const [i, load] of loads.entries()) {
        if (i) requireElf(loads[i - 1].addr + loads[i - 1].mem <= load.addr, "overlapping loads");
    }
    const interp = unique(programs.filter((s) => s.type === 3), "INTERP");
    requireElf(interp.size > 1 && bytes[interp.off + interp.size - 1] === 0, "INTERP size");
    const sections = Array.from({ length: u16(60) }, (_, index) => {
        const p = u64(40) + 64 * index;
        const type = u32(p + 4), off = u64(p + 24), size = u64(p + 32);
        if (type !== 8) range(off, size);
        return { index, key: u32(p), type, flags: u64(p + 8), addr: u64(p + 16), off, size,
            link: u32(p + 40), info: u32(p + 44), stride: u64(p + 56), name: "" };
    });
    type Section = typeof sections[number];
    const string = (table: Section, index: number) => {
        requireElf(table?.type === 3 && index < table.size, "string index");
        const end = bytes.indexOf(0, table.off + index);
        requireElf(end >= table.off + index && end < table.off + table.size, "unterminated string");
        return bytes.toString("latin1", table.off + index, end);
    };
    for (const s of sections) s.name = string(sections[u16(62)], s.key);
    const allocated = sections.filter((s) => s.flags & 2 && s.size).sort((a, b) => a.addr - b.addr);
    const executable = sections.filter((s) => s.flags & 4).sort((a, b) => a.addr - b.addr);
    for (const [i, s] of allocated.entries()) {
        if (i) requireElf(allocated[i - 1].addr + allocated[i - 1].size <= s.addr, "overlapping sections");
        const load = unique(loads.filter((l) => s.addr >= l.addr && s.addr + s.size <= l.addr + l.mem), s.name);
        if (s.type !== 8) requireElf(s.off - load.off === s.addr - load.addr && s.off + s.size <= load.off + load.size, `mapping ${s.name}`);
        requireElf(Boolean(load.flags & 1) === Boolean(s.flags & 4), `executable mapping ${s.name}`);
    }
    for (const s of executable) requireElf(s.flags === 6 && s.type === 1 && s.size && !(s.size % 4) && !(s.addr % 4) &&
        executable.filter((e) => e.name === s.name).length === 1, `code section ${s.name}`);
    for (const load of loads.filter((s) => s.flags & 1)) {
        const code = executable.filter((s) => s.addr >= load.addr && s.addr < load.addr + load.size);
        requireElf(load.mem === load.size && code.length && !(load.addr % 4) && !(load.size % 4), "uncovered executable load");
        let cursor = load.off;
        for (const s of code) {
            // lld can insert trap/zero alignment padding between output sections.
            for (; cursor < s.off; cursor += 4) requireElf([0, 0xd4200000].includes(u32(cursor)), "uncovered code");
            cursor = s.off + s.size;
        }
        requireElf(cursor === load.off + load.size, "uncovered executable tail");
    }
    // AArch64 mapping symbols can mark literal pools even inside SHF_EXECINSTR.
    // Do not interpret such data as code, even if the listing omits its label.
    for (const symtab of sections.filter((s) => s.type === 2 || s.type === 11)) {
        requireElf(symtab.stride === 24 && !(symtab.size % 24), "symbol table size");
        for (let p = symtab.off; p < symtab.off + symtab.size; p += 24) {
            const owner = sections[u16(p + 6)];
            if (owner && (owner.flags & 4)) {
                const name = string(sections[symtab.link], u32(p));
                requireElf(!/^\$d(?:\.|$)/.test(name) && (bytes[p + 4] & 15) !== 1, "data in executable section");
            }
        }
    }
    const table = (name: string, type: number, stride: number, link?: Section) => {
        const s = unique(sections.filter((item) => item.name === name), name);
        requireElf(allocated.includes(s) && s.type === type && s.stride === stride && (!stride || !(s.size % stride)) &&
            (!link || s.link === link.index), `invalid table ${name}`);
        return s;
    };
    const strings = table(".dynstr", 3, 0);
    const symbols = table(".dynsym", 11, 24, strings);
    const rela = table(".rela.plt", 4, 24, symbols);
    // No second relocation encoding may hide entries outside the RELA walk.
    const unsupported = [9, 19, 0x60000001, 0x60000002, 0x6fffff00]; // REL, RELR, Android packed
    requireElf(!sections.some((s) => unsupported.includes(s.type)), "unsupported relocation section");
    const dynamic = table(".dynamic", 6, 16, strings);
    const segment = unique(programs.filter((s) => s.type === 2), "DYNAMIC");
    requireElf(segment.off === dynamic.off && segment.addr === dynamic.addr && segment.size === dynamic.size, "dynamic mapping");
    const tags = new Map<number, number>();
    const libraries: string[] = [];
    let ended = false;
    for (let p = dynamic.off; p < dynamic.off + dynamic.size; p += 16) {
        const tag = u64(p), value = u64(p + 8);
        if (!tag) { ended = true; continue; }
        requireElf(!ended, "entry after DT_NULL");
        if (tag === 1) libraries.push(string(strings, value));
        else {
            requireElf(!tags.has(tag), `duplicate dynamic tag ${tag}`);
            tags.set(tag, value);
        }
    }
    requireElf(ended && (tags.get(0x6ffffffb)! & 0x08000000) && tags.get(23) === rela.addr && tags.get(2) === rela.size &&
        tags.get(20) === 7 && tags.get(6) === symbols.addr && tags.get(11) === 24 && tags.get(5) === strings.addr &&
        tags.get(10) === strings.size && tags.get(9) === 24, "dynamic table mismatch");
    requireElf(libraries.length && JSON.stringify(libraries.sort()) === JSON.stringify([...needed].sort()), "DT_NEEDED mismatch");

    for (const tag of [17, 18, 19, 35, 36, 37, 0x6ffffffa, 0x6000000f, 0x60000010, 0x60000011,
        0x60000012, 0x6fffe000, 0x6fffe001, 0x6fffe003])
        requireElf(!tags.has(tag), "unsupported relocation tag");
    // This decoder only supports imported versions. Neither half of the
    // DT_VERDEF/DT_VERDEFNUM pair (nor a definition section) is evidence of a need.
    requireElf(!tags.has(0x6ffffffc) && !tags.has(0x6ffffffd) &&
        !sections.some((s) => s.type === 0x6ffffffd || s.name === ".gnu.version_d"), "unsupported version definitions");
    const got = table(".got.plt", 1, 0);
    requireElf(tags.get(3) === got.addr && got.size === 24 + rela.size / 3 && !(got.addr % 8) && (got.flags & 1), "PLTGOT layout");
    const writes = new Set<number>();
    const claim = (addr: number, size: number) => {
        requireElf(!(addr % 8) && loads.some((l) => (l.flags & 2) && addr >= l.addr && addr + size <= l.addr + l.mem),
            "invalid relocation destination");
        for (let p = addr; p < addr + size; p += 8) {
            requireElf(!writes.has(p), "overlapping relocation destinations");
            writes.add(p);
        }
    };
    const others = sections.filter((s) => s !== rela && (s.type === 4 || s.name === ".rela.dyn"));
    if (others.length || tags.has(7) || tags.has(8) || tags.has(0x6ffffff9)) {
        const dyn = table(".rela.dyn", 4, 24, symbols);
        const relative = tags.get(0x6ffffff9) ?? 0;
        requireElf(others.length === 1 && tags.get(7) === dyn.addr && tags.get(8) === dyn.size &&
            relative <= dyn.size / 24, "DT_RELA mismatch");
        for (let p = dyn.off; p < dyn.off + dyn.size; p += 24) {
            const type = u32(p + 8), addr = u64(p);
            // ELF64 ABS64, GLOB_DAT, RELATIVE, TLS*, TLSDESC (two words), IRELATIVE.
            // Unknown widths cannot be checked for partial overlap.
            requireElf([257, 1025, 1027, 1028, 1029, 1030, 1031, 1032].includes(type) && u32(p + 12) < symbols.size / 24 &&
                (p >= dyn.off + relative * 24 || type === 1027), "invalid non-PLT RELA");
            const size = type === 1031 ? 16 : 8;
            requireElf(addr + size <= got.addr || addr >= got.addr + got.size, "non-PLT relocation overlaps PLTGOT");
            claim(addr, size);
        }
    }
    const versions = new Map<number, { name: string; provider: string }>();
    const bindings: VersionBinding[] = [];
    const providers = new Set<string>();
    const versym = tags.has(0x6ffffff0) ? table(".gnu.version", 0x6fffffff, 2, symbols) : undefined;
    if (versym) {
        requireElf(versym.size === symbols.size / 12 && tags.get(0x6ffffff0) === versym.addr, "version table");
        const needs = table(".gnu.version_r", 0x6ffffffe, 0, strings);
        requireElf(tags.get(0x6ffffffe) === needs.addr && tags.get(0x6fffffff) === needs.info && needs.info, "version needs");
        // LLD groups all Verneed headers before the contiguous Vernaux lists.
        // Also accept interleaved lists, with exact offsets and no gaps in either layout.
        const grouped = needs.info > 1 && u32(needs.off + 12) === 16;
        let p = needs.off, end = needs.off + (grouped ? 16 * needs.info : 0);
        for (let i = 0; i < needs.info; i++) {
            const aux = grouped ? end : p + 16;
            requireElf(p + 16 <= needs.off + needs.size && u16(p) === 1 && u16(p + 2) && u32(p + 8) === aux - p &&
                libraries.includes(string(strings, u32(p + 4))), "version provider");
            const provider = string(strings, u32(p + 4));
            requireElf(!providers.has(provider), "duplicate version provider");
            providers.add(provider);
            end = aux + 16 * u16(p + 2);
            const next = grouped ? 16 : end - p;
            requireElf(u32(p + 12) === (i + 1 === needs.info ? 0 : next) && end <= needs.off + needs.size, "version chain");
            for (let q = aux; q < end; q += 16) {
                const index = u16(q + 6), name = string(strings, u32(q + 8));
                // Vernaux carries the SysV ELF hash of the version string.
                let hash = 0;
                for (const ch of name) {
                    hash = (hash << 4) + ch.charCodeAt(0);
                    hash = (hash ^ ((hash & 0xf0000000) >>> 24)) & 0x0fffffff;
                }
                requireElf(index > 1 && index < 0x8000 && !versions.has(index) && name && u32(q) === hash &&
                    u32(q + 12) === (q + 16 === end ? 0 : 16), "version auxiliary");
                requireElf(!u16(q + 4), "unsupported version flags");
                versions.set(index, { name, provider });
            }
            p += next;
        }
        requireElf(end === needs.off + needs.size, "version tail");
    } else requireElf(!tags.has(0x6ffffffe) && !tags.has(0x6fffffff) && !sections.some((s) => s.name.startsWith(".gnu.version")), "missing versions");
    const names = new Map<number, string>();
    requireElf(imports.length === symbols.size / 24 - 1, "dynsym length");
    requireElf(bytes.subarray(symbols.off, symbols.off + 24).every((v) => !v), "null symbol");
    for (let i = 1; i < symbols.size / 24; i++) {
        const p = symbols.off + i * 24;
        const name = string(strings, u32(p)), binding = bytes[p + 4] >> 4;
        const versionIndex = versym ? u16(versym.off + 2 * i) : 1;
        const need = versions.get(versionIndex);
        const version = versionIndex === 1 ? null : need?.name;
        const row = imports[i - 1];
        requireElf(name && (binding === 1 || binding === 2) && version !== undefined &&
            row.index === i && row.defined === Boolean(u16(p + 6)) && row.name === name && row.version === version &&
            row.versionIndex === (version === null ? null : versionIndex) &&
            row.bind === (binding === 1 ? "GLOBAL" : "WEAK"), `dynamic symbol or version index ${i}`);
        if (row.defined) continue;
        requireElf(![...names.values()].includes(name), "duplicate import");
        if (need) bindings.push({ name, versionIndex, provider: need.provider });
        names.set(i, name);
    }
    const slots = new Map<number, string>();
    for (let p = rela.off; p < rela.off + rela.size; p += 24) {
        claim(u64(p), 8);
        const slot = u64(p), name = names.get(u32(p + 12));
        requireElf(u32(p + 8) === 1026 && !u64(p + 16) && name && !slots.has(slot) && !(slot % 8) &&
            slot >= got.addr + 24 && slot < got.addr + got.size, "JUMP_SLOT");
        slots.set(slot, name);
    }
    const plt = table(".plt", 1, 0);
    requireElf(executable.includes(plt) && plt.size === 32 + slots.size * 16, "stub count");
    const decodeSlot = (delta: number) => {
        const p = plt.off + delta, page = u32(p), load = u32(p + 4), add = u32(p + 8);
        const displacement = ((page >>> 5 & 0x7ffff) << 2) | (page >>> 29 & 3);
        const offset = (load >>> 10 & 4095) * 8;
        requireElf(((page & 0x9f00001f) >>> 0) === 0x90000010 && ((load & 0xffc003ff) >>> 0) === 0xf9400211 &&
            ((add & 0xffc003ff) >>> 0) === 0x91000210 && (add >>> 10 & 4095) === offset && u32(p + 12) === 0xd61f0220, "stub instructions");
        return (Math.floor((plt.addr + delta) / 4096) + sign(displacement, 21)) * 4096 + offset;
    };
    requireElf(u32(plt.off) === 0xa9bf7bf0 && decodeSlot(4) === got.addr + 16 &&
        [20, 24, 28].every((n) => u32(plt.off + n) === 0xd503201f), "PLT resolver");
    const stubs = new Map<number, string>();
    for (let delta = 32; delta < plt.size; delta += 16) {
        const slot = decodeSlot(delta), name = slots.get(slot);
        requireElf(name && ![...stubs.values()].includes(name), "unmatched stub");
        slots.delete(slot);
        stubs.set(plt.addr + delta, name);
    }
    const calls: PltIdentity["calls"] = [];
    for (const s of executable) for (let i = 0; i < s.size; i += 4) {
        const word = u32(s.off + i), pc = s.addr + i;
        if ((word & 0x7c000000) !== 0x14000000) continue;
        const target = pc + sign(word, 26) * 4;
        if (target < plt.addr || target >= plt.addr + plt.size) continue;
        const name = stubs.get(target);
        requireElf(name, "branch inside PLT outside stub entry");
        calls.push({ name, site: hex(pc), target: hex(target), opcode: word >>> 31 ? "bl" : "b" });
    }
    requireElf(calls.length, "no direct PLT transfers");
    const pending = new Map(calls.map((call) => [call.site, call]));
    const labels = new Map(stubs);
    const unseen = new Set(executable);
    let current: Section | undefined, offset = 0, lastLabel = -1;
    for (const raw of listing.split("\n")) {
        const line = raw.trim();
        if (!line || (!current && /^.+:\s+file format elf64-littleaarch64$/.test(line))) continue;
        const section = /^Disassembly of section (\S+):$/.exec(line);
        if (section) {
            requireElf(!current || offset === current.size, "short section listing");
            current = unique([...unseen].filter((s) => s.name === section[1]), "listing section");
            unseen.delete(current);
            offset = 0;
            continue;
        }
        requireElf(current, "unexpected listing prefix");
        const pc = current.addr + offset;
        const label = /^([0-9a-f]+) <(.+)>:$/.exec(line);
        if (label) {
            requireElf(lastLabel !== pc && parseInt(label[1], 16) === pc && offset < current.size &&
                !label[2].startsWith("$d"), "listing label");
            lastLabel = pc;
            if (stubs.has(pc) || label[2].includes("@plt")) {
                requireElf(labels.has(pc) && label[2] === `${labels.get(pc)}@plt`, "stub label");
                labels.delete(pc);
            }
            continue;
        }
        const row = /^([0-9a-f]+):\s+([0-9a-f]{8})\s+([a-z][\w.]*)(?:\s+(.+))?$/.exec(line);
        requireElf(row && offset < current.size && parseInt(row[1], 16) === pc &&
            parseInt(row[2], 16) === u32(current.off + offset), `listing word ${hex(pc)}`);
        const word = u32(current.off + offset);
        const call = pending.get(hex(pc));
        const operands = (row[4] ?? "").split(/\s*(?:\/\/|;)/)[0].trim();
        if (call) {
            const branch = /^0x([0-9a-f]+) <([^>]+)@plt>$/.exec(operands);
            requireElf(row[3] === call.opcode && branch && hex(parseInt(branch[1], 16)) === call.target &&
                branch[2] === call.name, `listing transfer ${hex(pc)}`);
            pending.delete(hex(pc));
        } else if ((word & 0x7c000000) === 0x14000000 || row[3] === "b" || row[3] === "bl") {
            const target = /^0x([0-9a-f]+)(?: <[^>]+>)?$/.exec(operands);
            requireElf(target && !operands.includes("@plt") && (word & 0x7c000000) === 0x14000000 &&
                row[3] === (word >>> 31 ? "bl" : "b") && parseInt(target[1], 16) === pc + sign(word, 26) * 4, "extra branch");
        }
        offset += 4;
    }
    requireElf(current && offset === current.size && !unseen.size && !pending.size && !labels.size, "incomplete listing");
    const pltSites = { stubs: [...stubs].map(([address, name]) => ({ name, address: hex(address) })), calls };
    return { pltSites, bindings };
}
