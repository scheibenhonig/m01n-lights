import esphome.codegen as cg
from esphome.components import button
import esphome.config_validation as cv
from esphome.const import ENTITY_CATEGORY_CONFIG

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA, M01NLamp, m01n_ns

DEPENDENCIES = ["m01n"]

M01NForgetButton = m01n_ns.class_("M01NForgetButton", button.Button)

CONF_FORGET = "forget"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        cv.Optional(CONF_FORGET): button.button_schema(
            M01NForgetButton,
            entity_category=ENTITY_CATEGORY_CONFIG,
            icon="mdi:link-variant-off",
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_FORGET):
        b = await button.new_button(conf)
        cg.add(b.set_hub(hub))
