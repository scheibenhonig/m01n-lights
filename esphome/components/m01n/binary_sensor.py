import esphome.codegen as cg
from esphome.components import binary_sensor
import esphome.config_validation as cv
from esphome.const import (
    DEVICE_CLASS_BATTERY_CHARGING,
    DEVICE_CLASS_CONNECTIVITY,
    ENTITY_CATEGORY_DIAGNOSTIC,
)

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA

DEPENDENCIES = ["m01n"]

CONF_CHARGING = "charging"
CONF_CONNECTED = "connected"
CONF_STROBE = "strobe"
CONF_BOOST = "boost"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        cv.Optional(CONF_CHARGING): binary_sensor.binary_sensor_schema(
            device_class=DEVICE_CLASS_BATTERY_CHARGING,
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC,
        ),
        cv.Optional(CONF_CONNECTED): binary_sensor.binary_sensor_schema(
            device_class=DEVICE_CLASS_CONNECTIVITY,
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC,
        ),
        cv.Optional(CONF_STROBE): binary_sensor.binary_sensor_schema(icon="mdi:flash"),
        cv.Optional(CONF_BOOST): binary_sensor.binary_sensor_schema(
            icon="mdi:rocket-launch-outline", entity_category=ENTITY_CATEGORY_DIAGNOSTIC
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_CHARGING):
        cg.add(hub.set_charging_sensor(await binary_sensor.new_binary_sensor(conf)))
    if conf := config.get(CONF_CONNECTED):
        cg.add(hub.set_connected_sensor(await binary_sensor.new_binary_sensor(conf)))
    if conf := config.get(CONF_STROBE):
        cg.add(hub.set_strobe_sensor(await binary_sensor.new_binary_sensor(conf)))
    if conf := config.get(CONF_BOOST):
        cg.add(hub.set_boost_sensor(await binary_sensor.new_binary_sensor(conf)))
