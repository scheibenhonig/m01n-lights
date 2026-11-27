import esphome.codegen as cg
from esphome.components import number
import esphome.config_validation as cv
from esphome.const import ENTITY_CATEGORY_CONFIG, UNIT_MINUTE, UNIT_SECOND

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA, m01n_ns

DEPENDENCIES = ["m01n"]

M01NStrobeNumber = m01n_ns.class_("M01NStrobeNumber", number.Number, cg.Component)
M01NBoostTimeNumber = m01n_ns.class_("M01NBoostTimeNumber", number.Number, cg.Component)
M01NAutoOffNumber = m01n_ns.class_("M01NAutoOffNumber", number.Number, cg.Component)

CONF_STROBE = "strobe"
CONF_BOOST_TIME = "boost_time"
CONF_AUTO_OFF = "auto_off"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        # 0 = off, 1..10 = slow..fast, like the strobe channel of a DMX fixture
        cv.Optional(CONF_STROBE): number.number_schema(M01NStrobeNumber, icon="mdi:flash"),
        cv.Optional(CONF_BOOST_TIME): number.number_schema(
            M01NBoostTimeNumber, icon="mdi:timer-sand", unit_of_measurement=UNIT_SECOND,
            entity_category=ENTITY_CATEGORY_CONFIG,
        ),
        cv.Optional(CONF_AUTO_OFF): number.number_schema(
            M01NAutoOffNumber, icon="mdi:timer-off-outline", unit_of_measurement=UNIT_MINUTE,
            entity_category=ENTITY_CATEGORY_CONFIG,
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_STROBE):
        n = await number.new_number(conf, min_value=0, max_value=10, step=1)
        await cg.register_component(n, conf)
        cg.add(n.set_hub(hub))
    if conf := config.get(CONF_BOOST_TIME):
        n = await number.new_number(conf, min_value=10, max_value=300, step=10)
        await cg.register_component(n, conf)
    if conf := config.get(CONF_AUTO_OFF):
        n = await number.new_number(conf, min_value=1, max_value=100, step=1)
        await cg.register_component(n, conf)
        cg.add(n.set_hub(hub))
