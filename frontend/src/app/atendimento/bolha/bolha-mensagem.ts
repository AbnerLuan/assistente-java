import { ChangeDetectionStrategy, Component, booleanAttribute, computed, input, output } from '@angular/core';
import { ItemDaConversa, LadoDaMensagem } from '../../conversas/memoria/linha-do-tempo';

// TODO(design-system): bolha de mensagem de chat. Componente local até o design system ter o dele
// (docs/pendencias.md, seção 10).

// Só o que a bolha mostra: a conversa passa o item inteiro, o Modo sombra monta um só com o texto.
export type ItemDeBolha = Pick<ItemDaConversa, 'lado' | 'tipo' | 'texto' | 'criadoEm'> &
  Partial<Pick<ItemDaConversa, 'inicioDeSequencia'>>;

// Spec 25, só no atendimento: a imagem da bolha, aberta sob demanda. `disponivel` é a mensagem ter
// wa_msg_id (o backend manda imagem: true); sem ele a bolha diz "Imagem indisponível".
export interface ImagemDaBolha {
  disponivel: boolean;
  estado: 'nenhuma' | 'carregando' | 'pronta' | 'erro';
  url: string | null;
}

// Quem escreveu, sempre com ícone e texto: o fundo e a borda só reforçam.
const AUTOR: Record<LadoDaMensagem, { rotulo: string; classe: string; icone: string }> = {
  contato: { rotulo: 'Cliente', classe: 'otz-tag--neutra', icone: 'pi-comment' },
  ia: { rotulo: 'IA', classe: 'otz-tag--concluido', icone: 'pi-sparkles' },
  atendente: { rotulo: 'Colaborador', classe: 'otz-tag--novo', icone: 'pi-user' },
};

@Component({
  selector: 'app-bolha-mensagem',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './bolha-mensagem.css',
  template: `
    <div
      class="bolha-mensagem"
      [class]="'bolha-mensagem--' + item().lado"
      [class.bolha-mensagem--coluna]="naColuna()"
      [attr.data-lado]="item().lado"
    >
      <div class="bolha-mensagem__cabecalho">
        @if (mostraAutor()) {
          <span class="otz-tag otz-tag--pequena" [class]="autor().classe" data-autor>
            <i class="pi" [class]="autor().icone" aria-hidden="true"></i>{{ autor().rotulo }}
          </span>
          @if (nome(); as n) {
            <span class="bolha-mensagem__autor">{{ n }}</span>
          }
        }
        @if (hora(); as h) {
          <time class="bolha-mensagem__hora" [attr.datetime]="item().criadoEm">{{ h }}</time>
        }
      </div>
      <p class="bolha-mensagem__texto" [class.bolha-mensagem__texto--midia]="midia()">
        @if (item().tipo === 'audio') {
          <i class="pi pi-microphone bolha-mensagem__icone" aria-hidden="true"></i>
          <span class="otz-sr-only">Transcrição de áudio:&#32;</span>
        }
        <span class="bolha-mensagem__conteudo">{{ texto() }}</span>
      </p>
      @if (item().tipo === 'imagem' && imagem(); as img) {
        @if (!img.disponivel) {
          <p class="bolha-mensagem__secundario" data-imagem-indisponivel>Imagem indisponível</p>
        } @else {
          @if (img.estado === 'pronta' && img.url) {
            <img class="bolha-mensagem__imagem" [src]="img.url" [alt]="item().texto.trim() || 'Imagem recebida'" />
          } @else {
            @if (img.estado === 'erro') {
              <p class="bolha-mensagem__secundario" role="alert" data-imagem-erro>
                Não foi possível carregar a imagem.
              </p>
            }
            <button
              class="otz-botao otz-botao--secundario bolha-mensagem__ver"
              type="button"
              data-ver-imagem
              [disabled]="img.estado === 'carregando'"
              (click)="verImagem.emit()"
            >
              <i class="pi pi-image" aria-hidden="true"></i>
              {{ img.estado === 'carregando' ? 'Carregando…' : img.estado === 'erro' ? 'Tentar de novo' : 'Ver imagem' }}
            </button>
          }
        }
      }
    </div>
  `,
})
export class BolhaMensagem {
  readonly item = input.required<ItemDeBolha>();
  readonly autorNome = input<string | null>(null);
  // No Modo sombra cada lado já tem a sua coluna: a bolha ocupa a largura dela, sem ir para um lado.
  readonly naColuna = input(false, { transform: booleanAttribute });
  // Rótulo de cada lado, para quem não usa o vocabulário do atendimento (a Memória do PESSOAL).
  // Lado sem rótulo aqui fica com o do atendimento.
  // Spec 25: ausente fora do atendimento (a bolha fica como era); presente, a bolha de imagem ganha o botão.
  readonly imagem = input<ImagemDaBolha | null>(null);
  readonly verImagem = output<void>();
  // Spec 25: a mensagem do colaborador que saiu pelo painel
  readonly peloPainel = input(false, { transform: booleanAttribute });
  readonly rotulos = input<Partial<Record<LadoDaMensagem, string>>>({});
  // U16: o rótulo de autor só aparece quando muda quem fala (início de sequência); a IA sempre se identifica. Desligado (o padrão), a bolha é a de sempre:
  // a equipe, o Modo sombra e a Memória não mudam.
  readonly agruparAutor = input(false, { transform: booleanAttribute });

  protected readonly mostraAutor = computed(() => {
    const item = this.item();
    return !this.agruparAutor() || item.lado === 'ia' || item.inicioDeSequencia !== false;
  });

  protected readonly autor = computed(() => {
    const lado = this.item().lado;
    const autor = AUTOR[lado] ?? AUTOR.ia;
    const rotulos = this.rotulos();
    const rotulo = Object.hasOwn(rotulos, lado) ? rotulos[lado] : undefined;
    const base = rotulo ? { ...autor, rotulo } : autor;
    return lado === 'atendente' && this.peloPainel() ? { ...base, rotulo: `${base.rotulo} · pelo painel` } : base;
  });
  protected readonly nome = computed(() => this.autorNome()?.trim() || null);
  // Cada bolha mostra a própria hora; a gravada vem sem fuso, então corta a string em vez de converter.
  protected readonly hora = computed(() => this.item().criadoEm?.slice(11, 16) || null);
  protected readonly midia = computed(() => this.item().tipo === 'imagem' || this.item().tipo === 'midia');
  protected readonly texto = computed(() => {
    const item = this.item();
    if (item.tipo === 'imagem') return `[imagem] ${item.texto}`.trim();
    if (item.tipo === 'midia') return `[mídia] ${item.texto}`.trim();
    return item.texto;
  });
}
