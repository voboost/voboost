# Buttons Component

[Screen](component-screen.md) | [Tabs](component-tabs.md) | [Panel](component-panel.md) | [Section](component-section.md) | [Radio](component-radio.md) | [Checkbox](component-checkbox.md) | [Button](component-button.md) | **Buttons** | [Select](component-select.md) | [Dialog](component-dialog.md) | [Popup](component-popup.md) | [Toast](component-toast.md) | [Text](component-text.md) | [Hint](component-hint.md) | [Font](component-font.md) | [Theme](component-theme.md) | [Language](component-language.md)

**English** | [Русский](component-buttons.ru.md)

Use `Buttons` for a row of [buttons](component-button.md) sharing a selection. Setting the value in code is not a user tap.

## Architecture

- **[Buttons.java](../../voboost-components/src/main/java/ru/voboost/components/buttons/Buttons.java)** — Java Custom View: `LinearLayout` that lays out optional title/description text plus a row of child `Button` views (rendering is delegated to the buttons)
- **[Buttons.compose.kt](../../voboost-components/src/main/java/ru/voboost/components/buttons/Buttons.compose.kt)** — Kotlin Compose wrapper: lightweight AndroidView integration

## Usage

### Java

```java
List<ButtonConfig> configs = Arrays.asList(
    new ButtonConfig("value1", "Option 1"),
    new ButtonConfig("value2", "Option 2")
);

Buttons buttons = new Buttons(context);
buttons.setButtons(configs);
buttons.setTheme(Theme.FREE_DARK);
buttons.setSelectedValue("value1");
buttons.setOnValueChangeListener(newValue -> {
    // Handle selection change
});
parentLayout.addView(buttons);
```

### Kotlin (recommended — DSL)

Configure `Buttons.Builder` in the `Section.kt` extension. It calls `create()` and `build()` for you.

```kotlin
section.addButtons(Theme.FREE_DARK, Language.EN, configs, "value1") {
    title(titles)
    margin(0, 20, 0, 20)
    onValueChange { /* Handle selection change */ }
}
```

### Kotlin (View API)

```kotlin
val configs = listOf(
    ButtonConfig("value1", "Option 1"),
    ButtonConfig("value2", "Option 2")
)

val buttons = Buttons(context).apply {
    setButtons(configs)
    setTheme(Theme.FREE_DARK)
    setSelectedValue("value1")
    setOnValueChangeListener { newValue ->
        // Handle selection change
    }
}
parentLayout.addView(buttons)
```

### Compose

```kotlin
val configs = listOf(
    ButtonConfig("value1", "Option 1"),
    ButtonConfig("value2", "Option 2")
)

Buttons(
    buttons = configs,
    theme = Theme.FREE_DARK,
    selectedValue = "value1",
    onValueChange = { newValue ->
        // Handle selection change
    }
)
```

## API

### Java Custom View

```java
// Configuration
void setButtons(List<ButtonConfig> buttons)
void setSelectedValue(String value)
String getSelectedValue()

// Optional text
void setTitle(Map<String, String> text)              // Localized title above everything
void setDescriptionAbove(Map<String, String> text)    // Localized description below the title
void setRightText(Map<String, String> text)           // Localized text to the right
void setDescription(Map<String, String> text)         // Localized description below

// Theme & Language
void setTheme(Theme theme)
Theme getCurrentTheme()
void setLanguage(Language language)
Language getCurrentLanguage()

// Margin (managed by parent Section)
void setMargin(int left, int top, int right, int bottom)
int getMarginLeft()
int getMarginTop()
int getMarginRight()
int getMarginBottom()
boolean isMarginSet()

// Events
void setOnValueChangeListener(OnValueChangeListener listener)

interface OnValueChangeListener {
    void onValueChange(String newValue);
}
```

Localized setters and Builder methods capture immutable insertion-order snapshots. Resolution uses
the exact language, then the first non-null captured value, then `""`; later caller-map mutation
does not affect the view.

### Builder API

Use `Buttons.create` in Java or the [Kotlin DSL](#kotlin-recommended--dsl) for the same builder.

```java
Buttons buttons = Buttons.create(context, Theme.FREE_DARK, Language.EN, configs, "value1")
    .title(titles)
    .descriptionAbove(descAbove)
    .rightText(right)
    .description(desc)
    .margin(0, 20, 0, 20)
    .onValueChange(newValue -> { /* ... */ })
    .build();
```

```java
static Buttons.Builder create(Context, Theme, Language, List<ButtonConfig> buttons, String selectedValue)

// Builder methods (each returns the Builder for chaining)
Builder title(Map<String, String> title)
Builder descriptionAbove(Map<String, String> descriptionAbove)
Builder rightText(Map<String, String> rightText)
Builder description(Map<String, String> description)
Builder marginTop(int top)
Builder marginBottom(int bottom)
Builder marginLeft(int left)
Builder marginRight(int right)
Builder margin(int left, int top, int right, int bottom)
Builder onValueChange(OnValueChangeListener listener)
Buttons build()
```

### Compose Wrapper

```kotlin
@Composable
fun Buttons(
    buttons: List<ButtonConfig>,
    theme: Theme,
    title: Map<String, String>? = null,
    descriptionAbove: Map<String, String>? = null,
    selectedValue: String? = null,
    onValueChange: ((String) -> Unit)? = null,
    rightText: Map<String, String>? = null,
    description: Map<String, String>? = null,
    language: Language? = null,
    onViewCreated: ((Buttons) -> Unit)? = null
)
```

Passing `null` clears that label or the stored selection; `language = null` restores the default (`en`). Setting `onValueChange` to `null` removes the listener. Supplying another callback reuses the native listener with the latest callback, so `A → B → null → A` never dispatches to B at the end. `onViewCreated` runs only when creating a view, not on recomposition.

### ButtonConfig

```java
public class ButtonConfig {
    @NonNull
    private final String value;  // Unique identifier
    @NonNull
    private final String text;  // Display text
    @NonNull
    private final ButtonStyle style;  // Informational only — always rendered as SECONDARY

    public ButtonConfig(@NonNull String value, @NonNull String text, @NonNull ButtonStyle style)
    public ButtonConfig(@NonNull String value, @NonNull String text)  // Defaults to SECONDARY
}
```

`ButtonConfig.style` is retained for API compatibility. `updateButtonStyles()` forces every button to `SECONDARY`, regardless of its configuration or the selected value.

## Layout

```
┌───────┐ ┌─────────┐  Right text (optional)
│ Btn 1 │ │ Btn 2   │
└───────┘ └─────────┘
Description text below (optional, marginTop 14px)
```

## Themes

[ButtonsTheme](../../voboost-components/src/main/java/ru/voboost/components/buttons/ButtonsTheme.java) sets the group text to `#ccffffff` in both dark themes and `#cc1a1e28` in both light themes. Child backgrounds come from [Button](component-button.md): white in light themes, `#373f4a` in Free Dark and `#40444a` in Dreamer Dark.

## Selection

- `getSelectedValue()` reports the stored value. A programmatic `setSelectedValue()` sends no event.
- Each child click stores its value and calls the registered listener once, even if that value was already selected.

## Dimensions

All sizes in **pixels** (automotive requirement). Button geometry lives in `ButtonTheme`;
container gaps and label sizes live in `ButtonsDimensions`. The title text size (32px) is set
directly in `Buttons.init`, larger than the 24px description/right-text.

| Property | Value |
|----------|-------|
| Button height | 70px |
| Button corner radius | 35px (pill shape) |
| Button text size | 28px |
| Button horizontal padding | 38px |
| Button gap | 10px (each child carries a 10px left margin, including the first) |
| Buttons to text gap | 20px |
| Buttons to description gap | 14px |
| Title text size | 32px |
| Description / right-text size | 24px |

## Performance

`rebuildButtons()` reuses existing views by position and updates their text and listeners. It creates only the extra buttons needed or removes surplus views. After a reorder, check that each tap returns the new value for its position.

## File Structure

```
buttons/
├── Buttons.java             # Core implementation
├── Buttons.compose.kt               # Compose wrapper
├── ButtonConfig.java         # Button configuration
├── ButtonsTheme.java         # Colors, dimensions, schemes
├── Buttons.test/
│   ├── ButtonsTestUnit.java  # Unit tests
│   └── ButtonsTestVisual.java # Visual regression tests
└── Buttons.screenshots/     # Reference images
```
