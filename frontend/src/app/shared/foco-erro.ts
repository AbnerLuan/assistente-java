import { AbstractControl } from '@angular/forms';
import { Avisos } from './avisos';

// Campos de "texto ainda não incluído" (data do feriado, telefone) levam data-fora-do-salvar: não bloqueiam o envio.
const INVALIDO =
  '[aria-invalid="true"]:not([data-fora-do-salvar]), input.ng-invalid:not([data-fora-do-salvar]), ' +
  'select.ng-invalid, textarea.ng-invalid';

// O nome do campo como a pessoa o lê: o rótulo ligado ao controle, ou o aria-label, ou o id.
function nomeDoCampo(controle: HTMLElement): string {
  const rotulos = controle.id ? document.querySelectorAll(`label[for="${CSS.escape(controle.id)}"]`) : [];
  const rotulo = rotulos[0]?.textContent ?? controle.getAttribute('aria-label') ?? '';
  const limpo = rotulo.replace(/\s+/g, ' ').trim();
  return limpo || controle.id || 'inválido';
}

// Spec 37, D1: o Salvar nunca fica desabilitado por campo inválido. Ao enviar com erro, marca todos os
// campos, leva o foco e a rolagem ao primeiro inválido e devolve o nome dele (null se não achou nenhum).
// `form` é opcional: as telas que validam por signals só têm o aria-invalid no DOM.
export function focarPrimeiroErro(form: AbstractControl | null, host: HTMLElement): string | null {
  form?.markAllAsTouched();
  const primeiro = host.querySelector<HTMLElement>(INVALIDO);
  if (!primeiro) return null;
  primeiro.scrollIntoView?.({ block: 'center', behavior: 'smooth' });
  primeiro.focus?.();
  return nomeDoCampo(primeiro);
}

// Foca o primeiro erro e mostra "Corrija o campo X". Devolve true se havia erro (e nada deve ser enviado).
export function avisarPrimeiroErro(avisos: Avisos, form: AbstractControl | null, host: HTMLElement): boolean {
  const nome = focarPrimeiroErro(form, host);
  if (nome === null) {
    if (form?.invalid) {
      avisos.erro(new Error('Corrija os campos marcados.'));
      return true;
    }
    return false;
  }
  avisos.erro(new Error(`Corrija o campo ${nome}`));
  return true;
}
