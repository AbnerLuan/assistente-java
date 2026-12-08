import { ChangeDetectionStrategy, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { ConfigurarService } from './configurar.service';

// Spec X, lote 2 (DXL2.5, X6): o estado vazio único das telas que dependem do WhatsApp, enquanto nenhum número do cliente está conectado (o mesmo sinal da etapa 4 da ativação).
// Nenhum botão de conectar: quem conecta é a equipe, junto com o cliente, na conversa de ativação.
export const FRASE_ANTES_DE_CONECTAR = 'Aparece aqui depois que o seu WhatsApp for conectado na conversa de ativação';

@Component({
  selector: 'app-antes-de-conectar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  styles: `
    .antes__texto { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; font: inherit; }
  `,
  template: `
    <div class="otz-estado" data-antes-de-conectar>
      <p class="otz-estado__texto">{{ frase }}</p>
    </div>
    @if (comLeitura() && leitura(); as l) {
      <!-- O que a equipe já preencheu, só para ler: sem Salvar -->
      <section class="otz-card" aria-labelledby="antes-instrucoes" data-leitura-da-equipe>
        <h2 class="otz-secao__titulo" id="antes-instrucoes">O que a equipe já preencheu</h2>
        @if (l.informacoes) {
          <h3 class="otz-secao__subtitulo">Serviços e informações</h3>
          <p class="antes__texto" data-leitura-informacoes>{{ l.informacoes }}</p>
        }
        @if (l.instrucoes) {
          <h3 class="otz-secao__subtitulo">Como a IA atende</h3>
          <p class="antes__texto" data-leitura-instrucoes>{{ l.instrucoes }}</p>
        }
      </section>
    }
  `,
})
export class AntesDeConectar {
  private readonly servico = inject(ConfigurarService);
  protected readonly frase = FRASE_ANTES_DE_CONECTAR;
  // O número cuja configuração a equipe já pode ter preenchido (só em Configurar a IA)
  readonly numeroId = input<number | null>(null);
  readonly comLeitura = input(false);
  protected readonly leitura = signal<{ instrucoes: string; informacoes: string } | null>(null);

  constructor() {
    effect(() => {
      const id = this.numeroId();
      if (!this.comLeitura() || id === null) return;
      untracked(() =>
        this.servico.obter(id).subscribe({
          next: (c) => this.leitura.set(c.instrucoes || c.informacoes ? { instrucoes: c.instrucoes, informacoes: c.informacoes } : null),
          // Sem a leitura a tela fica só com a frase: nada a mostrar não é erro
          error: () => this.leitura.set(null),
        }),
      );
    });
  }
}
