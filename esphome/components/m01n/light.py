import esphome.codegen as cg
from esphome.components import light
from esphome.components.light.effects import RGB_EFFECTS, register_effect, validate_effects
import esphome.config_validation as cv
from esphome.const import (
    CONF_COLD_WHITE_COLOR_TEMPERATURE,
    CONF_CONSTANT_BRIGHTNESS,
    CONF_EFFECTS,
    CONF_GAMMA_CORRECT,
    CONF_NAME,
    CONF_OUTPUT_ID,
    CONF_WARM_WHITE_COLOR_TEMPERATURE,
)

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA, m01n_ns

DEPENDENCIES = ["m01n"]

M01NLight = m01n_ns.class_("M01NLight", light.LightOutput, cg.Component)
M01NStrobeEffect = m01n_ns.class_("M01NStrobeEffect", light.LightEffect)

CONF_FLASH_TIME = "flash_time"
CONF_DARK_TIME = "dark_time"

# Strobe times the lamp knows, by index (seconds).
STROBE_TIMES = [0.01, 0.05, 0.1, 0.5, 1.0, 2.0, 3.0, 4.0]


def strobe_index(value):
    """Accept a time period and pick the closest time the lamp supports."""
    value = cv.positive_time_period_milliseconds(value)
    seconds = value.total_milliseconds / 1000
    return min(range(len(STROBE_TIMES)), key=lambda i: abs(STROBE_TIMES[i] - seconds))


@register_effect(
    "m01n_strobe",
    M01NStrobeEffect,
    "Strobe",
    {
        cv.Optional(CONF_FLASH_TIME, default="500ms"): strobe_index,
        cv.Optional(CONF_DARK_TIME, default="500ms"): strobe_index,
    },
)
async def m01n_strobe_effect_to_code(config, effect_id):
    effect = cg.new_Pvariable(effect_id, config[CONF_NAME])
    cg.add(effect.set_times(config[CONF_FLASH_TIME], config[CONF_DARK_TIME]))
    return effect


CONFIG_SCHEMA = cv.All(
    light.RGB_LIGHT_SCHEMA.extend(
        {
            cv.GenerateID(CONF_OUTPUT_ID): cv.declare_id(M01NLight),
            cv.Optional(
                CONF_COLD_WHITE_COLOR_TEMPERATURE, default="6500K"
            ): cv.color_temperature,
            cv.Optional(
                CONF_WARM_WHITE_COLOR_TEMPERATURE, default="2700K"
            ): cv.color_temperature,
            cv.Optional(CONF_CONSTANT_BRIGHTNESS, default=False): cv.boolean,
            # The lamp's percentages are already perceptual (the original app sets them linearly).
            cv.Optional(CONF_GAMMA_CORRECT, default=1.0): cv.positive_float,
            # BLE needs no fades: every step would be a radio message.
            cv.Optional(
                light.CONF_DEFAULT_TRANSITION_LENGTH, default="0s"
            ): cv.positive_time_period_milliseconds,
            cv.Optional(CONF_EFFECTS): validate_effects(RGB_EFFECTS + ["m01n_strobe"]),
        }
    ).extend(M01N_CHILD_SCHEMA),
)


async def to_code(config):
    var = cg.new_Pvariable(config[CONF_OUTPUT_ID])
    await cg.register_component(var, config)
    await light.register_light(var, config)
    hub = await cg.get_variable(config[CONF_M01N_ID])
    cg.add(var.set_hub(hub))
    cg.add(var.set_cold_white_temperature(config[CONF_COLD_WHITE_COLOR_TEMPERATURE]))
    cg.add(var.set_warm_white_temperature(config[CONF_WARM_WHITE_COLOR_TEMPERATURE]))
    cg.add(var.set_constant_brightness(config[CONF_CONSTANT_BRIGHTNESS]))
