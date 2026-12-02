package cloud.cholewa.media.television;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

//The payload of the SSAP registration of an LG webOS television (HAS-533): the signed manifest of the open-source
//clients (com.lge.test - the same text in aiopylgtv handshake.py and LGWebOSRemote payload.py, verified on the
//television of the house by the probe of HAS-532) and the client key handed out at the pairing. With a key it knows the
//television answers "registered" at once; the pairing itself is never made by the service
final class LgRegistration {

    private static final String SIGNATURE =
        "eyJhbGdvcml0aG0iOiJSU0EtU0hBMjU2Iiwia2V5SWQiOiJ0ZXN0LXNpZ25pbmctY2VydCIsInNpZ25hdHVyZVZlcnNpb24iOjF9.hrVRgjCwXVvE2OOSp"
            + "DZ58hR+59aFNwYDyjQgKk3auukd7pcegmE2CzPCa0bJ0ZsRAcKkCTJrWo5iDzNhMBWRyaMOv5zWSrthlf7G128qvIlpMT0YNY+n/FaOHE73uLrS/g"
            + "7swl3/qH/BGFG2Hu4RlL48eb3lLKqTt2xKHdCs6Cd4RMfJPYnzgvI4BNrFUKsjkcu+WD4OO2A27Pq1n50cMchmcaXadJhGrOqH5YmHdOCj5NSHzJ"
            + "YrsW0HPlpuAx/ECMeIZYDh6RMqaFM2DXzdKX9NmmyqzJ3o/0lkk/N97gfVRLW5hA29yeAwaCViZNCP8iC9aO0q9fQojoa7NQnAtw==";

    private static final String MANIFEST_TEXT = """
        {
          "appVersion": "1.1",
          "manifestVersion": 1,
          "permissions": ["LAUNCH", "LAUNCH_WEBAPP", "APP_TO_APP", "CLOSE", "TEST_OPEN", "TEST_PROTECTED", "CONTROL_AUDIO",
            "CONTROL_DISPLAY", "CONTROL_INPUT_JOYSTICK", "CONTROL_INPUT_MEDIA_RECORDING", "CONTROL_INPUT_MEDIA_PLAYBACK",
            "CONTROL_INPUT_TV", "CONTROL_POWER", "CONTROL_TV_SCREEN", "READ_APP_STATUS", "READ_CURRENT_CHANNEL",
            "READ_INPUT_DEVICE_LIST", "READ_NETWORK_STATE", "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST",
            "WRITE_NOTIFICATION_TOAST", "READ_POWER_STATE", "READ_COUNTRY_INFO", "CONTROL_INPUT_TEXT",
            "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS", "READ_SETTINGS"],
          "signatures": [{"signature": "%s", "signatureVersion": 1}],
          "signed": {
            "appId": "com.lge.test",
            "created": "20140509",
            "localizedAppNames": {"": "LG Remote App", "ko-KR": "\\uB9AC\\uBAA8\\uCEE8 \\uC571",
              "zxx-XX": "\\u041B\\u0413 R\\u044D\\u043Cot\\u044D A\\u041F\\u041F"},
            "localizedVendorNames": {"": "LG Electronics"},
            "permissions": ["TEST_SECURE", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD", "READ_INSTALLED_APPS",
              "READ_LGE_SDX", "READ_NOTIFICATIONS", "SEARCH", "WRITE_SETTINGS", "WRITE_NOTIFICATION_ALERT", "CONTROL_POWER",
              "READ_CURRENT_CHANNEL", "READ_RUNNING_APPS", "READ_UPDATE_INFO", "UPDATE_FROM_REMOTE_APP",
              "READ_LGE_TV_INPUT_EVENTS", "READ_TV_CURRENT_TIME"],
            "serial": "2f930e2d2cfe083771f68e4fe7bb07",
            "vendorId": "com.lge"
          }
        }
        """.formatted(SIGNATURE);

    private final ObjectNode manifest;

    LgRegistration(final JsonMapper jsonMapper) {
        this.manifest = (ObjectNode) jsonMapper.readTree(MANIFEST_TEXT);
    }

    //a new payload per session - never pairs: PROMPT only names how a pairing would be made, the key decides
    ObjectNode payload(final JsonMapper jsonMapper, final String clientKey) {
        final ObjectNode payload = jsonMapper.createObjectNode();
        payload.put("forcePairing", false);
        payload.put("pairingType", "PROMPT");
        payload.set("manifest", manifest);
        payload.put("client-key", clientKey);
        return payload;
    }
}
