use anyhow::{Context, Result, bail, ensure};
use semver::Version;
use serde::Deserialize;
use std::fs;
use std::path::Path;

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(deny_unknown_fields)]
pub struct Definition {
    pub schema: u32,
    pub release: String,
    pub channel: String,
    #[serde(default)]
    pub base_release: Option<String>,
    pub repositories: Option<Repositories>,
    pub source: Option<ProductSource>,
    pub android: Android,
    pub compatibility: Compatibility,
    pub gates: Gates,
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Android {
    pub version_code: u64,
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(deny_unknown_fields)]
pub struct Repositories {
    pub app: String,
    pub agents: String,
    pub inject: String,
    pub installer: String,
    pub logo: String,
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Compatibility {
    pub installer_protocol: u32,
    pub operation_protocol: u32,
    pub app_daemon_protocol: u32,
    pub agent_catalog_schema: u32,
    pub agent_entry_abi: u32,
    pub implant_abi: u32,
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(deny_unknown_fields)]
pub struct Gates {
    pub host: Vec<String>,
    pub emulator: Vec<String>,
    pub device: Vec<String>,
    pub vehicle: Vec<String>,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Repository {
    App,
    Agents,
    Inject,
}

impl Repositories {
    pub fn commit(&self, repository: Repository) -> &str {
        match repository {
            Repository::App => &self.app,
            Repository::Agents => &self.agents,
            Repository::Inject => &self.inject,
        }
    }
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct ProductSource {
    pub commit: String,
    tree: String,
    authoring_sha256: String,
    inventory_version: u32,
    components: std::collections::BTreeMap<String, Component>,
    pub keys: std::collections::BTreeMap<String, String>,
}

#[derive(Clone, Debug, Deserialize, Eq, PartialEq)]
#[serde(deny_unknown_fields)]
struct Component {
    path: String,
    tree: String,
}

impl ProductSource {
    fn validate(&self) -> Result<()> {
        let digest = |s: &str| {
            s.len() == 64
                && s.bytes()
                    .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
        };
        ensure!(
            self.inventory_version == 1
                && is_full_commit(&self.commit)
                && is_full_commit(&self.tree)
                && digest(&self.authoring_sha256),
            "invalid product source"
        );
        ensure!(
            self.components.len() == 4
                && self.keys.len() == 5
                && self.keys.contains_key("product")
                && self.keys.values().all(|key| digest(key)),
            "invalid producer inventory"
        );
        for name in ["app", "agents", "inject", "installer"] {
            let component = self.components.get(name).context("missing component")?;
            ensure!(
                component.path == format!("src/{name}")
                    && is_full_commit(&component.tree)
                    && self.keys.contains_key(name),
                "invalid component {name}"
            );
        }
        Ok(())
    }
}

impl Definition {
    pub fn apk_commit(&self) -> &str {
        match &self.source {
            Some(source) => &source.commit,
            None => {
                &self
                    .repositories
                    .as_ref()
                    .expect("validated historical definition")
                    .app
            }
        }
    }
    pub fn producer_key(&self, repository: Repository) -> &str {
        match &self.source {
            Some(source) => {
                &source.keys[match repository {
                    Repository::App => "app",
                    Repository::Agents => "agents",
                    Repository::Inject => "inject",
                }]
            }
            None => self
                .repositories
                .as_ref()
                .expect("validated historical definition")
                .commit(repository),
        }
    }
    // Parsing and independent reconstruction are both mandatory. Bind the
    // digest to the very bytes that were parsed, not a later path lookup.
    pub fn load_resolved(path: &Path, base: bool) -> Result<(Self, String)> {
        use sha2::{Digest, Sha256};
        let bytes = fs::read(path)?;
        let definition: Self = toml::from_str(std::str::from_utf8(&bytes)?)?;
        definition.validate(path)?;
        ensure!(
            definition.schema == 2,
            "historical definition is not a build input"
        );
        let result = std::process::Command::new("node")
            .arg(Path::new(env!("CARGO_MANIFEST_DIR")).join("../tools/release/release-identity.ts"))
            .arg(if base { "--verify-base" } else { "--verify" })
            .arg(path)
            .output()?;
        ensure!(
            result.status.success(),
            "resolved definition differs from Git"
        );
        let digest = hex::encode(Sha256::digest(&bytes));
        let verified: serde_json::Value = serde_json::from_slice(&result.stdout)?;
        ensure!(
            verified["sha256"] == digest,
            "definition changed during verification"
        );
        Ok((definition, digest))
    }
    pub fn load(path: &Path) -> Result<Self> {
        let source = fs::read_to_string(path)
            .with_context(|| format!("read release definition {}", path.display()))?;
        let definition: Self = toml::from_str(&source)
            .with_context(|| format!("parse release definition {}", path.display()))?;
        definition.validate(path)?;
        Ok(definition)
    }

    /// Load the editable authoring input (release/version.toml). The filename
    /// rule only applies to immutable resolved snapshots named <release>.toml;
    /// this entry point validates everything else and must only be used for
    /// the current authoring input, never for downstream compose/verify.
    #[cfg(test)]
    pub fn load_authoring(path: &Path) -> Result<Self> {
        let source = fs::read_to_string(path)
            .with_context(|| format!("read authoring release input {}", path.display()))?;
        let definition: Self = toml::from_str(&source)
            .with_context(|| format!("parse authoring release input {}", path.display()))?;
        ensure!(
            definition.schema == 2
                && definition.source.is_none()
                && definition.repositories.is_none()
                && path.file_name().is_some_and(|name| name == "version.toml"),
            "invalid authoring input"
        );
        definition.validate_no_filename()?;
        Ok(definition)
    }

    pub fn validate(&self, path: &Path) -> Result<()> {
        self.validate_no_filename()?;
        ensure!(
            self.schema == 1 || self.source.is_some(),
            "unresolved v2 definition"
        );
        if let Some(name) = path.file_name().and_then(|value| value.to_str()) {
            ensure!(
                name == format!("{}.toml", self.release),
                "definition filename must equal <release>.toml"
            );
        }
        Ok(())
    }

    fn validate_no_filename(&self) -> Result<()> {
        ensure!(
            matches!(self.schema, 1 | 2),
            "unsupported definition schema {}",
            self.schema
        );
        let version = canonical_version(&self.release, "release")?;
        match self.channel.as_str() {
            "stable" => ensure!(
                version.pre.is_empty(),
                "stable release must not have a prerelease"
            ),
            "beta" => ensure!(
                !version.pre.is_empty() && version.pre.as_str().starts_with("beta"),
                "beta release must use a beta prerelease"
            ),
            value => bail!("unsupported channel {value:?}"),
        }

        if let Some(base) = &self.base_release {
            let base = canonical_version(base, "base_release")?;
            ensure!(base < version, "base_release must be older than release");
        }

        if self.schema == 1 {
            ensure!(self.source.is_none(), "historical definition with source");
            let repos = self.repositories.as_ref().context("missing repositories")?;
            for (name, value) in [
                ("app", &repos.app),
                ("agents", &repos.agents),
                ("inject", &repos.inject),
                ("installer", &repos.installer),
                ("logo", &repos.logo),
            ] {
                ensure!(
                    is_full_commit(value),
                    "repositories.{name} must be a full 40-character lowercase Git commit"
                );
            }
        } else {
            ensure!(
                self.repositories.is_none(),
                "v2 cannot contain repository pins"
            );
            if let Some(source) = &self.source {
                source.validate()?;
            }
        }
        ensure!(
            (1..=crate::manifest::MAX_APK_VERSION_CODE).contains(&self.android.version_code),
            "android.versionCode must be in 1..={}",
            crate::manifest::MAX_APK_VERSION_CODE
        );

        for (name, value) in [
            ("installerProtocol", self.compatibility.installer_protocol),
            ("operationProtocol", self.compatibility.operation_protocol),
            ("appDaemonProtocol", self.compatibility.app_daemon_protocol),
            (
                "agentCatalogSchema",
                self.compatibility.agent_catalog_schema,
            ),
            ("agentEntryAbi", self.compatibility.agent_entry_abi),
            ("implantAbi", self.compatibility.implant_abi),
        ] {
            ensure!(value > 0, "compatibility.{name} must be positive");
        }

        for (kind, gates) in [
            ("host", &self.gates.host),
            ("emulator", &self.gates.emulator),
            ("device", &self.gates.device),
            ("vehicle", &self.gates.vehicle),
        ] {
            ensure!(
                !gates.is_empty(),
                "gates.{kind} must name at least one required gate"
            );
            for gate in gates {
                ensure!(
                    !gate.trim().is_empty() && gate == gate.trim(),
                    "gates.{kind} contains an empty or non-canonical name"
                );
            }
        }
        Ok(())
    }

    pub fn validate_apk_version_code(&self, observed: u64) -> Result<()> {
        ensure!(
            observed == self.android.version_code,
            "APK versionCode {observed} differs from source definition android.versionCode {}",
            self.android.version_code
        );
        Ok(())
    }
}

fn canonical_version(value: &str, field: &str) -> Result<Version> {
    let parsed = Version::parse(value).with_context(|| format!("{field} must be strict SemVer"))?;
    ensure!(
        parsed.to_string() == value,
        "{field} must use canonical SemVer spelling"
    );
    Ok(parsed)
}

pub(crate) fn is_full_commit(value: &str) -> bool {
    value.len() == 40
        && value
            .bytes()
            .all(|byte| byte.is_ascii_digit() || (b'a'..=b'f').contains(&byte))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn source(extra: &str) -> String {
        format!(
            r#"schema = 1
release = "1.0.0-beta1"
channel = "beta"
{extra}
[repositories]
app = "1111111111111111111111111111111111111111"
agents = "2222222222222222222222222222222222222222"
inject = "3333333333333333333333333333333333333333"
installer = "4444444444444444444444444444444444444444"
logo = "6666666666666666666666666666666666666666"

[android]
versionCode = 1000006

[compatibility]
installerProtocol = 1
operationProtocol = 1
appDaemonProtocol = 1
agentCatalogSchema = 1
agentEntryAbi = 1
implantAbi = 1

[gates]
host = ["component-checks"]
emulator = ["android-9-arm64"]
device = ["android-9-root"]
vehicle = ["free-09-6.0.3"]
"#
        )
    }

    #[test]
    fn accepts_full_commits_without_manual_artifact_mode() {
        let definition: Definition = toml::from_str(&source("")).unwrap();
        definition
            .validate(&PathBuf::from("1.0.0-beta1.toml"))
            .unwrap();
    }

    #[test]
    fn source_definition_excludes_retired_license_repository() {
        let valid = source("");
        let definition: Definition = toml::from_str(&valid).unwrap();
        definition
            .validate(&PathBuf::from("1.0.0-beta1.toml"))
            .unwrap();
        let retired = valid.replace(
            "[repositories]",
            "[repositories]\nlicense = \"5555555555555555555555555555555555555555\"",
        );
        let error = toml::from_str::<Definition>(&retired).unwrap_err();
        assert!(error.to_string().contains("unknown field `license`"));
    }

    #[test]
    fn rejects_manual_build_or_reuse_mode() {
        let error = toml::from_str::<Definition>(&source("mode = \"build\"\n")).unwrap_err();
        assert!(error.to_string().contains("unknown field `mode`"));
    }

    #[test]
    fn authoring_cannot_substitute_for_a_snapshot() {
        let directory = tempfile::tempdir().unwrap();
        let authoring = directory.path().join("version.toml");
        fs::write(&authoring, include_str!("version.toml")).unwrap();
        let parsed = Definition::load_authoring(&authoring).unwrap();
        assert!(parsed.validate(Path::new("1.0.0-beta1.toml")).is_err());
        fs::write(&authoring, source("")).unwrap();
        assert!(Definition::load_authoring(&authoring).is_err());
    }

    #[test]
    fn rejects_short_commit() {
        let value = source("").replace(&"1".repeat(40), "deadbeef");
        let definition: Definition = toml::from_str(&value).unwrap();
        assert!(
            definition
                .validate(&PathBuf::from("1.0.0-beta1.toml"))
                .is_err()
        );
    }

    #[test]
    fn source_definition_conformance_rejects_every_bounded_field_class() {
        let path = PathBuf::from("1.0.0-beta1.toml");
        let definition: Definition = toml::from_str(&source("")).unwrap();
        definition.validate(&path).unwrap();

        let mut invalid = definition.clone();
        invalid.schema = 2;
        assert!(invalid.validate(&path).is_err());

        let mut invalid = definition.clone();
        invalid.channel = "stable".into();
        assert!(invalid.validate(&path).is_err());

        let mut invalid = definition.clone();
        invalid.base_release = Some(invalid.release.clone());
        assert!(invalid.validate(&path).is_err());

        assert!(
            definition
                .validate(&PathBuf::from("different.toml"))
                .is_err()
        );

        let mut invalid = definition.clone();
        invalid.compatibility.implant_abi = 0;
        assert!(invalid.validate(&path).is_err());

        let mut invalid = definition.clone();
        invalid.android.version_code = 0;
        assert!(invalid.validate(&path).is_err());

        definition.validate_apk_version_code(1_000_006).unwrap();
        assert!(definition.validate_apk_version_code(1_000_007).is_err());

        for kind in 0..4 {
            let mut invalid = definition.clone();
            match kind {
                0 => invalid.gates.host.clear(),
                1 => invalid.gates.emulator.clear(),
                2 => invalid.gates.device.clear(),
                3 => invalid.gates.vehicle.clear(),
                _ => unreachable!(),
            }
            assert!(invalid.validate(&path).is_err());
        }
    }
}
