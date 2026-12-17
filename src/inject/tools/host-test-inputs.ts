// These fixtures exercise private functions in the production translation unit.
// Compile the identical implementation and mock preamble on the host and in both NDK checks.
export function hostTestInputs(entry: string): string[] {
    switch (entry) {
        case "pstate_production_test.c":
            return ["-DVOBOOST_PSTATE_HOST_TEST", "-include", "test/host_implementation.h"];
        case "symtab_resolver_test.cpp":
            return ["-DVOBOOST_SYMTAB_HOST_TEST", "-include", "test/host_implementation.h"];
        case "hook_stage_record_test.cpp":
        case "hook_publication_test.cpp":
        case "inline_hook_transaction_test.cpp":
            return ["-DVOBOOST_PUBLICATION_HOST_TEST", "-include", "test/host_implementation.h"];
        default:
            return [];
    }
}

if (import.meta.main) {
    const flags = hostTestInputs(process.argv[2]);
    if (!flags.length) throw new Error("missing translation unit for host test");
    console.log(flags.join(" "));
}
