# Theme

[Screen](component-screen.md) | [Tabs](component-tabs.md) | [Panel](component-panel.md) | [Section](component-section.md) | [Radio](component-radio.md) | [Checkbox](component-checkbox.md) | [Button](component-button.md) | [Buttons](component-buttons.md) | [Select](component-select.md) | [Dialog](component-dialog.md) | [Popup](component-popup.md) | [Toast](component-toast.md) | [Text](component-text.md) | [Hint](component-hint.md) | [Font](component-font.md) | **Theme** | [Language](component-language.md)

**English** | [Русский](component-theme.ru.md)

Shared theme enum for all Voboost components.

## File

**[Theme.java](../../voboost-components/src/main/java/ru/voboost/components/theme/Theme.java)** — Java enum, used directly by both Java and Kotlin code.

**[IThemable.java](../../voboost-components/src/main/java/ru/voboost/components/theme/IThemable.java)** — Interface for theme propagation in container components.

## Values

| Enum                  | String value    |
|-----------------------|-----------------|
| `Theme.FREE_LIGHT`    | `"free-light"`  |
| `Theme.FREE_DARK`     | `"free-dark"`   |
| `Theme.DREAMER_LIGHT` | `"dreamer-light"`|
| `Theme.DREAMER_DARK`  | `"dreamer-dark"` |

## API

```java
// Instance methods
@NonNull String getValue()              // string representation for serialization
boolean isLight()                        // true for FREE_LIGHT, DREAMER_LIGHT
boolean isDark()                         // true for FREE_DARK, DREAMER_DARK
boolean isFree()                         // true for FREE_LIGHT, FREE_DARK
boolean isDreamer()                      // true for DREAMER_LIGHT, DREAMER_DARK

// Static methods
@NonNull static Theme fromValue(@Nullable String value)  // parse from string, default: FREE_DARK
static boolean isValidThemeValue(@Nullable String value) // strict validation
```

## Parsing Behavior

The `fromValue` method uses **case-insensitive** matching:
- `"free-light"`, `"FREE-LIGHT"`, `"Free-Light"` all return `Theme.FREE_LIGHT`
- Invalid values (null, empty, unknown) default to `Theme.FREE_DARK`
- `isValidThemeValue("FREE-LIGHT")` is false. Validation is case-sensitive. Neither method strips surrounding spaces: `" free-light "` fails validation and parses as `FREE_DARK`.

**Examples:**
```java
// Simple parsing - uses FREE_DARK fallback
Theme theme = Theme.fromValue(configValue);

// Strict validation - handle invalid input explicitly
if (Theme.isValidThemeValue(userInput)) {
    theme = Theme.fromValue(userInput);
} else {
    theme = Theme.FREE_DARK; // Explicit fallback
    // Show error to user
}
```

## Thread Safety

`Theme` enum is immutable and thread-safe:
- All enum values are constants (singletons)
- `getValue()` returns immutable string
- `fromValue()` is stateless and can be called concurrently
- No synchronization needed

## Design Decision

Java enum (not Kotlin) because:
1. Used directly in Java View code
2. Works seamlessly in Kotlin
3. No conversion needed between layers

Use the library’s `Theme` rather than defining an application-specific copy.

## Best Practices

1. **Prefer enum constants** over `fromValue()` when possible
   ```java
   // Good
   theme = Theme.FREE_LIGHT;
   // Acceptable (for dynamic values)
   theme = Theme.fromValue(configValue);
   ```

2. **Validate external input** before parsing
   ```java
   if (Theme.isValidThemeValue(userInput)) {
       theme = Theme.fromValue(userInput);
   } else {
       theme = Theme.FREE_DARK; // Default fallback
   }
   ```

3. **Use helper methods** for type checking
   ```java
   if (theme.isLight()) {
       // Apply light-specific styling
   }
   ```

## IThemable Interface

View containers propagate theme through `IThemable`. Not every object with `setTheme` implements it:

```java
public interface IThemable {
    void setTheme(Theme theme);           // Set theme for this component
    Theme getCurrentTheme();              // Current theme, or null if unset
    void propagateTheme(Theme theme);      // Propagate to children
}
```

**Implementation patterns:**
- `Screen` passes the theme to `Tabs`, the panels and the current `Toast`. `Panel` and `Section` call `setTheme()` on immediate `IThemable` children. Each child handles any deeper propagation.
- `Tabs`, `Text` and `Toast` have an empty `propagateTheme()`. `Button`, `Checkbox`, `Radio` and `Select` call `primitive.setTheme()`; `Hint` forwards to its own `setTheme()`.
- **Theme-aware non-IThemable** (Dialog, Popup): expose `setTheme(Theme)`/`getCurrentTheme()` but do NOT implement `IThemable`. They are overlay containers (not custom Views with children to propagate to), so implementing the interface is intentionally skipped.
