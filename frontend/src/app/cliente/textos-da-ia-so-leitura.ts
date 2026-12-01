import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CONTEXTO_DA_FICHA } from '../atendimento/contexto-da-ficha';
import { VerComoService } from '../equipe/ver-como.service';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { SECOES_DA_BASE, lerBase } from './base-da-ia';

// Spec U14: as seções do Configurar a IA são a fonte única das instruções e da base. A equipe vê aqui o texto montado, só leitura; para mudar, o botão leva ao Configurar a IA
// (no painel do cliente, direto; no da equipe, pelo "Ver como" do cliente, que já tem o fluxo de editar com motivo). Nada aqui grava.
@Component({
  selector: 'app-textos-da-ia-so-leitura',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="cliente-textos-ia" data-textos-so-leitura>
      <div class="otz-campo">
        <span class="otz-campo__rotulo" id="cliente-textos-ia-instrucoes">Instruções</span>
        @if (instrucoes()?.trim()) {
          <pre class="cliente-textos-ia__texto" aria-labelledby="cliente-textos-ia-instrucoes" data-texto="instrucoes">{{ instrucoes() }}</pre>
        } @else {
          <p class="otz-campo__ajuda" data-vazio="instrucoes">Sem instruções escritas.</p>
        }
      </div>
      <div class="otz-campo">
        <span class="otz-campo__rotulo" id="cliente-textos-ia-base">Base de conhecimento (por seção)</span>
        @for (s of secoes(); track s.id) {
          <div class="cliente-textos-ia__secao" [attr.data-secao]="s.id">
            <strong class="cliente-textos-ia__titulo">{{ s.titulo }}</strong>
            <pre class="cliente-textos-ia__texto">{{ s.texto }}</pre>
          </div>
        } @empty {
          <p class="otz-mensagem otz-mensagem--alerta" role="status" data-vazio="base">
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
            <span>A base está vazia: a IA não sabe nada da empresa e passa quase tudo para o colaborador.</span>
          </p>
        }
      </div>
      <div class="cliente-textos-ia__acao">
        @if (noPainelDoCliente()) {
          <a class="otz-botao" routerLink="/cliente/configurar" data-editar-no-configurar>
            <i class="pi pi-pencil" aria-hidden="true"></i>Editar em Configurar a IA
          </a>
        } @else if (clienteId(); as id) {
          <button
            type="button"
            class="otz-botao"
            data-editar-no-configurar
            [disabled]="verComo.abrindo() !== null"
            (click)="verComo.abrir(id, 'configurar')"
          >
            <i class="pi pi-pencil" aria-hidden="true"></i>Editar em Configurar a IA
          </button>
        } @else {
          <a class="otz-botao" routerLink="/equipe/clientes" data-editar-no-configurar>
            <i class="pi pi-pencil" aria-hidden="true"></i>Editar em Configurar a IA
          </a>
        }
        <span class="otz-campo__ajuda">Instruções e base se escrevem só no Configurar a IA, por seção.</span>
      </div>
      @if (verComo.erro(); as e) {
        <p class="otz-campo__erro" role="alert"><i class="pi pi-exclamation-circle" aria-hidden="true"></i>{{ e }}</p>
      }
    </div>
  `,
  styles: `
    .cliente-textos-ia {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      min-width: 0;
    }
    .cliente-textos-ia__texto {
      margin: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      max-height: 20rem;
      overflow: auto;
    }
    .cliente-textos-ia__titulo {
      display: block;
      margin: var(--otz-space-sm) 0 var(--otz-space-xs);
    }
    .cliente-textos-ia__acao {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-sm);
    }
  `,
})
export class TextosDaIaSoLeitura {
  readonly instrucoes = input<string | null>(null);
  readonly base = input<string | null>(null);

  protected readonly verComo = inject(VerComoService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });

  protected readonly noPainelDoCliente = computed(() => this.painel.modo() === 'cliente');
  protected readonly clienteId = computed(() => this.ficha?.clienteId() ?? null);
  // As seções com texto, na ordem do Configurar a IA (a mesma leitura que o servidor faz)
  protected readonly secoes = computed(() => {
    const textos = lerBase(this.base());
    return SECOES_DA_BASE.filter((s) => textos[s.id] !== '').map((s) => ({ id: s.id, titulo: s.titulo, texto: textos[s.id] }));
  });
}
