import esphome.codegen as cg
from esphome.components import select
import esphome.config_validation as cv
from esphome.const import ENTITY_CATEGORY_CONFIG

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA, m01n_ns

DEPENDENCIES = ["m01n"]

M01NSettingSelect = m01n_ns.class_("M01NSettingSelect", select.Select, cg.Component)
Kind = M01NSettingSelect.enum("Kind")

CONF_TRIPLE_CLICK = "triple_click"
CONF_MORSE_REPEAT = "morse_repeat"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        cv.Optional(CONF_TRIPLE_CLICK): select.select_schema(
            M01NSettingSelect, icon="mdi:gesture-tap", entity_category=ENTITY_CATEGORY_CONFIG
        ),
        cv.Optional(CONF_MORSE_REPEAT): select.select_schema(
            M01NSettingSelect, icon="mdi:repeat", entity_category=ENTITY_CATEGORY_CONFIG
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    for key, kind, options in (
        (CONF_TRIPLE_CLICK, Kind.TRIPLE_CLICK, ["Morse", "Strobe"]),
        (CONF_MORSE_REPEAT, Kind.MORSE_LOOP, ["Once", "Loop"]),
    ):
        if conf := config.get(key):
            s = await select.new_select(conf, options=options)
            await cg.register_component(s, conf)
            cg.add(s.set_hub(hub))
            cg.add(s.set_kind(kind))
