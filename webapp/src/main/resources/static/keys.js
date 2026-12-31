// click to copy, "/" to search
document.querySelectorAll(".copy").forEach((button) => button.addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText(button.dataset.value);
    button.textContent = "Copied";
  } catch {
    button.textContent = "Copy failed"; // clipboard needs https or localhost
  }
  setTimeout(() => (button.textContent = "Copy"), 1500);
}));

document.addEventListener("keydown", (event) => {
  if (event.key !== "/" || event.ctrlKey || event.metaKey || event.target.closest("input, textarea, select")) return;
  event.preventDefault();
  document.querySelector("[name=q]").focus();
});
