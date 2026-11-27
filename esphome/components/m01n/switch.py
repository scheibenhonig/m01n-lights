import esphome.codegen as cg
from esphome.components import switch
import esphome.config_validation as cv

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA, m01n_ns
from .number import M01NBoostTimeNumber

DEPENDENCIES = ["m01n"]

M01NBoostSwitch = m01n_ns.class_("M01NBoostSwitch", switch.Switch, cg.PollingComponent)

CONF_BOOST = "boost"
CONF_BOOST_TIME_ID = "boost_time_id"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        # super brightness; switches itself off after the boost time (number platform), default 60 s
        cv.Optional(CONF_BOOST): switch.switch_schema(
            M01NBoostSwitch, icon="mdi:white-balance-sunny", default_restore_mode="ALWAYS_OFF"
        ).extend({cv.Optional(CONF_BOOST_TIME_ID): cv.use_id(M01NBoostTimeNumber)}),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_BOOST):
        sw = await switch.new_switch(conf)
        await cg.register_component(sw, conf)
        cg.add(sw.set_hub(hub))
        if time_id := conf.get(CONF_BOOST_TIME_ID):
            cg.add(sw.set_time(await cg.get_variable(time_id)))
