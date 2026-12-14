import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ConversaDeExemplo } from './conversa-de-exemplo';
import { RodapeDaEmpresa } from './rodape-da-empresa';

// Moldura das telas de entrada com a marca Deu Retorno (cadastro, login e as telas de conta): no computador, a coluna petróleo com a
// promessa e a conversa de exemplo à esquerda e o conteúdo em areia à direita; até 820 px, uma faixa petróleo no
// topo e o conteúdo embaixo. O conteúdo projetado traz o h1 da tela (a moldura não tem nenhum).
@Component({
  selector: 'app-moldura-de-entrada',
  imports: [RouterLink, ConversaDeExemplo, RodapeDaEmpresa],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './moldura-de-entrada.css',
  template: `
    <div class="moldura dr-tela" [class.moldura--curta]="!venda()">
      <aside class="moldura__marca" aria-label="Deu Retorno">
        @if (venda()) {
        <svg class="moldura__seta" aria-hidden="true" focusable="false" viewBox="8 10 48 44" fill="none" stroke-width="6.5" stroke-linecap="round" stroke-linejoin="round">
          <path d="M28 20 17 31l11 11M17 31h20a11 11 0 0 1 11 11v3" />
        </svg>
        }
        <div class="moldura__topo">
          <img class="moldura__logo" src="/admin/marca/deu-retorno-logo-horizontal-negativo.svg" alt="Deu Retorno" width="7209" height="1200" />
          @if (linkRota(); as rota) {
            <a class="moldura__link-celular" [routerLink]="rota" data-moldura-link-celular>{{ linkTexto() }}</a>
          }
        </div>
        @if (venda()) {
        <div class="moldura__chamada">
          <p class="moldura__rotulo">Teste de 30 dias</p>
          <h2 class="moldura__promessa">Quem chama no WhatsApp recebe resposta em <span class="moldura__destaque">1 minuto.</span></h2>
          <p class="moldura__apoio">A qualquer hora. Quem perguntou e sumiu recebe uma nova mensagem. A gente configura.</p>
        </div>
        <app-conversa-de-exemplo class="moldura__exemplo" />
        <p class="moldura__slogan">Atendimento que dá retorno.</p>
        }
      </aside>
      <main class="moldura__conteudo">
        @if (linkRota(); as rota) {
          <p class="moldura__troca" data-moldura-link>
            {{ pergunta() }} <a [routerLink]="rota">{{ linkTexto() }}</a>
          </p>
        }
        <div class="moldura__bloco">
          <ng-content />
        </div>
        <!-- Spec CN, CN2: a identificação da empresa no fim do conteúdo, nas telas públicas -->
        <app-rodape-da-empresa class="moldura__rodape" />
      </main>
    </div>
  `,
})
export class MolduraDeEntrada {
  // "Já tem conta?" + "Entrar" → /login; sem rota, não aparece link nenhum
  readonly pergunta = input('');
  readonly linkTexto = input('');
  readonly linkRota = input<string | null>(null);
  // Spec Z, E8: o bloco de venda (promessa, conversa de exemplo, slogan) só no cadastro; nas outras telas, um cabeçalho curto com o logo
  readonly venda = input(false);
}
