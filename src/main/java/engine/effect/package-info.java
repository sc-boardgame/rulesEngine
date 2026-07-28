/**
 * Hook points and the card/keyword/module handler registry: named pipeline hooks ({@link
 * engine.effect.HookPoint}, e.g. {@code START_OF_BATTLE}, {@code COMPUTE_VALUES}, {@code
 * ON_UNIT_DESTROYED}) that {@link engine.catalog.Ability} data classifies against via {@link
 * engine.effect.HookRegistry}. Depends on {@code engine.state}, {@code engine.catalog}, {@code
 * engine.query}, and {@code engine.rules}.
 */
package engine.effect;
