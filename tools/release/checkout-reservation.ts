import { randomUUID } from "node:crypto";
import { closeSync, fstatSync, lstatSync, openSync, readFileSync, realpathSync, unlinkSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { git, PRODUCT, productHead } from "./product-source.ts";
import { producerGroups } from "./process.ts";

// Fixed producer paths are shared even by builds targeting different outputs.
// No stale-owner takeover: an interrupted process may leave detached children.
export async function withCheckoutReservation(action: () => Promise<void>) {
  productHead(PRODUCT);
  const gitDirectory = realpathSync(git(PRODUCT, "rev-parse", "--absolute-git-dir").trim());
  const marker = join(gitDirectory, "voboost-closure-build.owner");
  const token = `${process.pid}:build-closure ${randomUUID()}\n`;
  let fd: number;
  try {
    fd = openSync(marker, "wx", 0o600);
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "EEXIST")
      throw new Error(`producer checkout is reserved: ${marker}. Confirm all children have stopped before manual recovery.`);
    throw error;
  }
  try {
    writeFileSync(fd, token);
    const owner = fstatSync(fd, { bigint: true });
    const groups = new Set<number>();
    try {
      await producerGroups.run(groups, action);
    } finally {
      const current = lstatSync(marker, { bigint: true, throwIfNoEntry: false });
      if (groups.size || current?.dev !== owner.dev || current.ino !== owner.ino ||
          current.nlink !== 1n || readFileSync(marker, "utf8") !== token)
        throw new Error(`checkout ownership or child termination uncertain; inspect ${marker} before recovery`);
      unlinkSync(marker);
    }
  } finally {
    closeSync(fd);
  }
}
