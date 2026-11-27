"""M01N lights: ESPHome bridge for Mirfak / Gudsen "MOIN" BLE photo lamps."""

import esphome.codegen as cg
from esphome.components import ble_client, ble_device_base
import esphome.config_validation as cv
from esphome.const import CONF_ID

CODEOWNERS = ["@scheibenhonig"]
DEPENDENCIES = ["ble_client"]
AUTO_LOAD = ["ble_device_base"]
MULTI_CONF = True

CONF_M01N_ID = "m01n_id"
CONF_AUTO_DISCOVER = "auto_discover"

m01n_ns = cg.esphome_ns.namespace("m01n")
M01NLamp = m01n_ns.class_(
    "M01NLamp",
    cg.PollingComponent,
    ble_client.BLEClientNode,
    ble_device_base.ESPBTDeviceListener,
)

CONFIG_SCHEMA = (
    cv.Schema(
        {
            cv.GenerateID(): cv.declare_id(M01NLamp),
            cv.Optional(CONF_AUTO_DISCOVER, default=True): cv.boolean,
        }
    )
    .extend(cv.polling_component_schema("30s"))
    .extend(ble_client.BLE_CLIENT_SCHEMA)
    .extend(ble_device_base.BLE_DEVICE_SCHEMA)
)

M01N_CHILD_SCHEMA = cv.Schema({cv.GenerateID(CONF_M01N_ID): cv.use_id(M01NLamp)})


async def to_code(config):
    var = cg.new_Pvariable(config[CONF_ID])
    await cg.register_component(var, config)
    await ble_client.register_ble_node(var, config)
    await ble_device_base.register_ble_device(var, config)
    cg.add(var.set_auto_discover(config[CONF_AUTO_DISCOVER]))
