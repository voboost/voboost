import assert from "node:assert/strict";
import {readFileSync} from "node:fs";
import {resolve} from "node:path";
import {test} from "node:test";
import {checkReport} from "./check-rust-coverage.ts";
import {ROOT} from "./lib.ts";

function productReport() {
    const filename = resolve(ROOT, "daemon/src/product_candidate.rs");
    const source = readFileSync(filename, "utf8").split("\n");
    const functions = [
        ["21ProductCandidateStore", "recover_product_activation"],
        ["", "continue_generation_only_with_cut"],
    ].map(([owner, name]) => {
        const line = 1 + source.findIndex(text => text.includes(`fn ${name}(`));
        assert.ok(line > 0);
        return {
            name: `_RNvNtCs0_14voboost_inject17product_candidate${owner}${name.length}${name}`,
            filenames: [filename], count: 1, regions: [[line, 1, line, 40, 1, 0, 0, 0]],
        };
    });
    const summary = {lines: {covered: 2}, branches: {covered: 1}};
    return {data: [{functions, files: [{filename, summary}]}]};
}

test("both product functions must execute in the inject binary, not just its sibling", () => {
    checkReport("inject", productReport());
    assert.throws(() => checkReport("daemon", productReport()), /owner\/main.rs/);
    for (const index of [0, 1]) {
        const report = productReport();
        const fn = report.data[0].functions[index];
        fn.count = 0;
        assert.throws(() => checkReport("inject", report), /never executes/);
        fn.count = 1;
        fn.regions[0][4] = 0;
        assert.throws(() => checkReport("inject", report), /never executes/);
        report.data[0].functions.splice(index, 1);
        assert.throws(() => checkReport("inject", report), /never executes/);
    }
});

test("similar symbols, wrong source locations and missing branches are not coverage", () => {
    const report = productReport();
    const fn = report.data[0].functions[0];
    const symbol = fn.name;
    fn.name = `${symbol}0B5_`;
    assert.throws(() => checkReport("inject", report), /never executes/);
    fn.name = symbol;
    fn.regions[0][0]++;
    assert.throws(() => checkReport("inject", report), /never executes/);
    fn.regions[0][0]--;
    fn.filenames.unshift(`/unrelated${fn.filenames[0]}`);
    assert.throws(() => checkReport("inject", report), /never executes/);
    fn.filenames.shift();
    report.data[0].files[0].summary.branches.covered = 0;
    assert.throws(() => checkReport("inject", report), /no branches/);
});
