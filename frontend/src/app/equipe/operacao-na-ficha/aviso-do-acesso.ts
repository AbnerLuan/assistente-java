import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';

// Spec O, O4: o estado do acesso da equipe ao cliente (F4) nas abas só de leitura da ficha (Conversas e Indicadores): abrindo, aberto só para ver, com erro ou vencido (60 minutos, sem renovação).
@Component({
  selector: 'app-aviso-do-acesso',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (acesso().erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-acesso>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    } @else if (acesso().encerrado()) {
      <div class="otz-mensagem otz-mensagem--alerta" role="alert" data-acesso-encerrado>
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>Acesso encerrado. Reabra a aba para continuar.</span>
      </div>
    } @else if (acesso().modo()) {
      <!-- Spec U5, U26: o mesmo formato da faixa das abas que editam (cartão com o aviso), sem o botão: aqui não há o que editar -->
      <section class="otz-card" aria-label="Acesso da equipe a este cliente" data-acesso data-modo="ver">
        <p data-texto-acesso>Você está vendo este cliente só para leitura. A abertura fica registrada na auditoria dele e o acesso se encerra ao sair desta aba.</p>
      </section>
    } @else {
      <p role="status" data-abrindo>Abrindo o acesso ao cliente…</p>
    }
  `,
})
export class AvisoDoAcesso {
  readonly acesso = input.required<AcessoNaFicha>();
}
