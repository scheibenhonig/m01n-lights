import esphome.codegen as cg
from esphome.components import sensor
import esphome.config_validation as cv
from esphome.const import (
    CONF_BATTERY_LEVEL,
    DEVICE_CLASS_BATTERY,
    ENTITY_CATEGORY_DIAGNOSTIC,
    STATE_CLASS_MEASUREMENT,
    UNIT_PERCENT,
)

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA

CONF_AUTO_OFF = "auto_off"

DEPENDENCIES = ["m01n"]

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        cv.Optional(CONF_BATTERY_LEVEL): sensor.sensor_schema(
            unit_of_measurement=UNIT_PERCENT,
            accuracy_decimals=0,
            device_class=DEVICE_CLASS_BATTERY,
            state_class=STATE_CLASS_MEASUREMENT,
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC,
        ),
        # raw "max. idle time" setting from the status frame; its unit is not known yet
        cv.Optional(CONF_AUTO_OFF): sensor.sensor_schema(
            accuracy_decimals=0,
            icon="mdi:timer-off-outline",
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC,
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_BATTERY_LEVEL):
        cg.add(hub.set_battery_sensor(await sensor.new_sensor(conf)))
    if conf := config.get(CONF_AUTO_OFF):
        cg.add(hub.set_auto_off_sensor(await sensor.new_sensor(conf)))
