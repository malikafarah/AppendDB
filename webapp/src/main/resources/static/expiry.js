// The quick expiry buttons. "Never" also tells the server to drop an expiry the key already has.
const box = document.getElementById("seconds");
const remove = document.querySelector("[name=removeExpiry]");
const hint = document.getElementById("hint");
const buttons = document.querySelectorAll("[data-seconds]");
const untouched = hint.textContent;

function show(pressed) {
  buttons.forEach((button) => button.setAttribute("aria-pressed", button === pressed));
  if (box.value) hint.textContent = `Expires ${box.value} seconds after saving`;
  else if (remove.value === "true" || !hint.dataset.left) hint.textContent = "Never expires";
  else hint.textContent = untouched;
}

buttons.forEach((button) => button.addEventListener("click", () => {
  box.value = button.dataset.seconds;
  remove.value = String(box.value === "");
  show(button);
}));

box.addEventListener("input", () => {
  remove.value = "false";
  show(null);
});
