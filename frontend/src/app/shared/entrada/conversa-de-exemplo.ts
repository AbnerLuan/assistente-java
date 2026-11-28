import { ChangeDetectionStrategy, Component } from '@angular/core';

// A conversa de exemplo da coluna da marca: a pergunta do cliente, a resposta em 1 minuto e a etiqueta.
@Component({
  selector: 'app-conversa-de-exemplo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './conversa-de-exemplo.css',
  template: `
    <figure class="conversa">
      <figcaption class="conversa__legenda">Conversa de exemplo</figcaption>
      <p class="conversa__balao conversa__balao--cliente">
        <span>Oi! Vi o anúncio de vocês. Qual o valor da avaliação?</span>
        <small class="conversa__hora">20:12</small>
      </p>
      <p class="conversa__balao conversa__balao--resposta">
        <span>Oi! A avaliação é gratuita e leva uns 30 minutos. Você já fez algum procedimento antes?</span>
        <small class="conversa__hora">20:13</small>
      </p>
      <p class="conversa__etiqueta"><span class="conversa__ponto" aria-hidden="true"></span>Respondido em 1 min</p>
    </figure>
  `,
})
export class ConversaDeExemplo {}
