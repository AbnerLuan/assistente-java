import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from '../shared/erro';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { EquipeService, MembroDaEquipe } from './equipe.service';

// O que o servidor devolve em código vira frase para o dono.
export function erroDosMembros(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  const detail = e instanceof HttpErrorResponse && typeof e.error?.detail === 'string' ? e.error.detail : '';
  if (status === 403 && detail === 'administrador') return 'Só o dono da equipe liga ou desliga a permissão de publicar a IA.';
  if (status === 403) return 'Só a equipe acessa esta tela.';
  if (status === 404) return 'Esse membro não está mais ativo na equipe.';
  if (status === 422 && detail === 'dono_ja_publica') return 'O dono já publica sempre: não há o que ligar.';
  if (status === 422) return 'Informe o motivo (3 a 500 caracteres).';
  return mensagemErro(e, 'Não foi possível salvar. Tente de novo.');
}

interface Pendencia {
  membro: MembroDaEquipe;
  ligar: boolean;
}

// Spec I2, CAI2.5: os membros da equipe com a chave "Pode publicar a IA" (desligada por padrão). Só o dono liga e desliga, sempre com motivo; cada mudança fica no histórico
// (quem e quando). Criar e editar membros segue pelo deploy/vps/equipe.sh.
@Component({
  selector: 'app-membros-da-equipe-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ConfirmacaoComMotivo],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .membros__linha {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--otz-space-md);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Membros da equipe</h1>
        <p class="otz-cabecalho-pagina__subtitulo">Quem pode publicar as Configurações da IA. O dono publica sempre; os demais só com a chave ligada aqui.</p>
      </div>
    </header>
    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }
    @if (ok()) {
      <div class="otz-mensagem otz-mensagem--info" role="status" data-ok><i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span></div>
    }
    @for (m of membros(); track m.id) {
      <section class="otz-card" [attr.data-membro]="m.login">
        <div class="membros__linha">
          <div>
            <h2 class="otz-secao__titulo">{{ m.nome }} ({{ m.login }})</h2>
            @if (m.papel === 'dono') {
              <p class="otz-kpi__referencia" data-dono>Dono: publica sempre.</p>
            } @else {
              <p class="otz-kpi__referencia" data-estado>
                Pode publicar a IA: {{ m.publicar_ia ? 'sim' : 'não' }}@if (m.em) { · desde {{ m.em }}@if (m.por) { por {{ m.por }} } }@if (m.motivo) { · {{ m.motivo }} }
              </p>
            }
          </div>
          @if (m.papel !== 'dono') {
            <button class="otz-botao" [class.otz-botao--secundario]="m.publicar_ia" type="button" data-alternar (click)="pedir(m)">
              {{ m.publicar_ia ? 'Desligar "Pode publicar a IA"' : 'Ligar "Pode publicar a IA"' }}
            </button>
          }
        </div>
        @if (pendente(); as p) {
          @if (p.membro.id === m.id) {
            <app-confirmacao-com-motivo
              [titulo]="p.ligar ? 'Deixar ' + m.nome + ' publicar a IA?' : 'Tirar de ' + m.nome + ' o poder de publicar a IA?'"
              [mensagem]="p.ligar ? 'Ela passa a gravar, publicar e voltar versões nas Configurações da IA. Cada publicação mostra quem a fez.' : 'Ela volta a só ver as Configurações da IA.'"
              [rotulo]="p.ligar ? 'Ligar' : 'Desligar'"
              [perigo]="!p.ligar"
              (confirmada)="confirmar($event)"
              (cancelada)="pendente.set(null)"
            />
          }
        }
      </section>
    } @empty {
      @if (!erro()) {
        <p class="otz-kpi__referencia" data-vazio>Nenhum membro.</p>
      }
    }
  `,
})
export class MembrosDaEquipePage {
  private readonly servico = inject(EquipeService);

  protected readonly membros = signal<MembroDaEquipe[]>([]);
  protected readonly pendente = signal<Pendencia | null>(null);
  protected readonly erro = signal('');
  protected readonly ok = signal('');

  constructor() {
    this.carregar();
  }

  private carregar(): void {
    this.servico.membros().subscribe({
      next: (lista) => this.membros.set(lista),
      error: (e: unknown) => this.erro.set(erroDosMembros(e)),
    });
  }

  protected pedir(membro: MembroDaEquipe): void {
    this.erro.set('');
    this.ok.set('');
    this.pendente.set({ membro, ligar: !membro.publicar_ia });
  }

  protected confirmar(motivo: string): void {
    const p = this.pendente();
    if (!p) return;
    this.servico.publicarIa(p.membro.id, p.ligar, motivo).subscribe({
      next: (atual) => {
        this.membros.update((lista) => lista.map((m) => (m.id === atual.id ? atual : m)));
        this.pendente.set(null);
        this.ok.set(p.ligar ? `${atual.nome} agora pode publicar a IA.` : `${atual.nome} não publica mais a IA.`);
      },
      error: (e: unknown) => {
        this.pendente.set(null);
        this.erro.set(erroDosMembros(e));
      },
    });
  }
}
