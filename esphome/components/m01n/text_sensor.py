import esphome.codegen as cg
from esphome.components import text_sensor
import esphome.config_validation as cv
from esphome.const import CONF_MAC_ADDRESS, ENTITY_CATEGORY_DIAGNOSTIC

from . import CONF_M01N_ID, M01N_CHILD_SCHEMA

DEPENDENCIES = ["m01n"]

CONF_FIRMWARE = "firmware"
CONF_TRIPLE_CLICK = "triple_click"

CONFIG_SCHEMA = M01N_CHILD_SCHEMA.extend(
    {
        cv.Optional(CONF_FIRMWARE): text_sensor.text_sensor_schema(
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC, icon="mdi:chip"
        ),
        cv.Optional(CONF_MAC_ADDRESS): text_sensor.text_sensor_schema(
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC, icon="mdi:bluetooth"
        ),
        cv.Optional(CONF_TRIPLE_CLICK): text_sensor.text_sensor_schema(
            entity_category=ENTITY_CATEGORY_DIAGNOSTIC, icon="mdi:gesture-tap"
        ),
    }
)


async def to_code(config):
    hub = await cg.get_variable(config[CONF_M01N_ID])
    if conf := config.get(CONF_FIRMWARE):
        cg.add(hub.set_firmware_sensor(await text_sensor.new_text_sensor(conf)))
    if conf := config.get(CONF_MAC_ADDRESS):
        cg.add(hub.set_address_sensor(await text_sensor.new_text_sensor(conf)))
    if conf := config.get(CONF_TRIPLE_CLICK):
        cg.add(hub.set_triple_click_sensor(await text_sensor.new_text_sensor(conf)))
