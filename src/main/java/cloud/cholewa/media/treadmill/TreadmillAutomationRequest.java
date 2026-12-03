package cloud.cholewa.media.treadmill;

//The body of PUT /treadmill/automation (HAS-538): enabled - the switch of the television rule, required
public record TreadmillAutomationRequest(Boolean enabled) {
}
