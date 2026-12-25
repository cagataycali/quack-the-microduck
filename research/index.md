# Firmware compatibility

The dashboard is tested with two versions of the MicroDuck firmware.

Automated tests cover both. Walking, turning, head control, the camera, the map and the audio bridge were checked on one real MicroDuck running daemon 0.24.2.

| Firmware | Protocol | Contract |
| --- | --- | --- |
| [7cc3999](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01) | 78 | Skill entries may omit load errors |
| [daemon 0.25.0](https://github.com/pollen-robotics/microduck/tree/daemon-v0.25.0) | 79 | Optional skill errors, roller restrictions |

The dashboard advertises API 79. It checks capabilities and uses the loaded skill names from `robot.policies`. A failed override may leave a working built-in move with the same name. The failed configuration is visible under **Care → How it moves**. Switching to roller mode blocks sitting down and starting autonomous play. Standing up and ending a game remain available.

## Transport

- TCP 9443 authenticates WebRTC signalling with the factory setup code. One ordered data channel carries commands and live state. A separate on-demand session serves the head IMU because the firmware shares an upstream socket with the depth sensor. That works on `zero3` boards, where `tofd` reads the sensor. On `beta` boards `robotd` reads it, but `mediad` still asks `tofd` (`Call::HeadImuStream => (Tof, Stream)` in `duck-ipc-proto`). There our program on the duck asks `robotd`.
- TCP 9444 authenticates the same identity and carries newline-delimited JSON in encrypted records. The server serializes management calls per duck and can read status while video is offline. Bluetooth uses the same command permissions.
- Internal operations, calibration and robot-only settings stay on the device. See [Care](https://cagataycali.github.io/quack-the-microduck/robot/#care) for the controls.

## Verification

Run `make protocol MICRODUCK=/path/to/microduck` with Cargo and either firmware revision. It compiles the firmware parser, route tables and Bluetooth responder against the dashboard fixtures. Run `make webrtc` for loopback video and control. Go through [Connect a real duck](https://cagataycali.github.io/quack-the-microduck/deployment/#connect-a-real-duck) before enabling motion on a real robot.
