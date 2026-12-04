const form = document.getElementById("device-pair");
if (form) {
  let ticket;
  try { ticket = sessionStorage.getItem("pw-pair") || ""; } catch { ticket = ""; }
  if (/^\d{6}\.[\w-]{20,80}$/.test(ticket)) {
    const digits = document.getElementById("digits");
    digits.value = ticket.slice(0,6);
    form.addEventListener("submit", () => {
      document.getElementById("ticket").value = digits.value === ticket.slice(0,6) ? ticket : "";
    });
  }
}
const check = document.getElementById("check");
if (check) {
  let timer;
  const schedule = () => {
    clearTimeout(timer);
    if (!document.hidden) timer = setTimeout(() => location.replace(check.href), 10000);
  };
  document.addEventListener("visibilitychange", schedule);
  schedule();
}
