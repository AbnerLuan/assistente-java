import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';

// Spec Suporte, S3 (D8): a aba do "ver como" abre /admin/acesso#acesso=<token>. O token é lido do fragmento e o fragmento é apagado do endereço antes de qualquer pedido
// (nada na barra nem no histórico); o AuthService.entrarComAcesso o guarda só na memória e na sessionStorage desta aba (spec U5 lote 3, U6: é o que deixa o F5 continuar no acesso), nunca na
// localStorage e nunca na URL.
@Component({
  selector: 'app-acesso-page',
  imports: [TelaEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada
      titulo="Ver como o cliente"
      subtitulo="Acesso da equipe Deu Retorno a um cliente."
    >
      <section class="otz-card" aria-labelledby="acesso-marca">
        <div class="otz-secao__cabecalho">
          <p class="otz-secao__titulo" id="acesso-marca" data-marca>Deu Retorno</p>
        </div>
        @if (falhou()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
            <i class="pi pi-times-circle" aria-hidden="true"></i>
            <span
              >Este acesso não vale mais ou o link está incompleto. Abra o "Ver como" de novo pela
              lista de clientes.</span
            >
          </div>
        } @else {
          <div class="otz-estado" role="status" aria-busy="true">
            <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>
            <p class="otz-estado__texto">Abrindo o painel do cliente…</p>
          </div>
        }
      </section>
    </app-tela-entrada>
  `,
})
export class AcessoPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly falhou = signal(false);

  constructor() {
    const documento = inject(DOCUMENT);
    const fragmento = documento.location.hash;
    const token = lerToken(fragmento);
    const janela = documento.defaultView;
    janela?.history.replaceState(
      janela.history.state,
      '',
      documento.location.pathname + documento.location.search,
    );
    if (!token) {
      this.falhou.set(true);
      return;
    }
    this.auth.entrarComAcesso(token, { clienteId: lerCliente(fragmento), modo: 'ver' });
    void this.router.navigateByUrl(DESTINOS.get(lerDestino(fragmento)) ?? '/cliente', { replaceUrl: true });
  }
}

// Spec K1, G4: onde a aba abre (lista fechada; qualquer outro valor cai no Início do cliente)
const DESTINOS = new Map([
  ['configurar', '/cliente/configurar'],
  ['ia', '/cliente/ia-avancada'],
  ['whatsapp', '/cliente/whatsapp'],
  ['agenda', '/cliente/agenda'],
]);

function lerDestino(fragmento: string): string {
  return new URLSearchParams(fragmento.replace(/^#/, '')).get('ir') ?? '';
}

// "#acesso=abc" → "abc"; vazio ou ausente → null.
function lerToken(fragmento: string): string | null {
  const token = new URLSearchParams(fragmento.replace(/^#/, '')).get('acesso')?.trim();
  return token ? token : null;
}

// "#acesso=abc&cliente=7" → 7 (o cliente do acesso, para o "Voltar à ficha" depois de encerrado); ausente ou inválido → null.
function lerCliente(fragmento: string): number | null {
  const n = Number(new URLSearchParams(fragmento.replace(/^#/, '')).get('cliente'));
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}
