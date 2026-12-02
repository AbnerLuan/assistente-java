import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { mensagemErro } from '../shared/erro';
import { dataHoraSp } from '../shared/formatos-da-equipe';
import { ConfirmacaoComMotivo } from './confirmacao-com-motivo';
import { ConfiguracoesDaIaService, PreviaDoContexto, RegrasFixas, VersaoPublicada } from './configuracoes-da-ia.service';

// Spec AG4 (DG4.9): a aba "Regras da agenda" de Configurações › IA. O que a IA lê para marcar, remarcar e cancelar na conversa: um texto com versões, no mesmo molde das regras fixas
// (rascunho, prévia, publicação com motivo, histórico e "voltar", que publica uma versão nova). Só o administrador, ou quem ele autorizar, grava e publica; os demais veem.
type Pendencia = { acao: 'publicar' | 'voltar'; versao?: number; titulo: string; mensagem: string; rotulo: string };

@Component({
  selector: 'app-regras-da-agenda-aba',
  imports: [ConfirmacaoComMotivo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .rag__linha {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
    }
    .rag__area {
      min-height: 18rem;
      width: 100%;
      font-family: var(--otz-fonte-mono, monospace);
    }
    .rag__bloco {
      white-space: pre-wrap;
      word-break: break-word;
      font-size: 0.875rem;
      padding: var(--otz-space-sm);
      border-radius: 0.375rem;
    }
    .rag__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-xs);
      list-style: none;
      padding: 0;
      margin: 0;
    }
  `,
  template: `
    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }
    @if (ok()) {
      <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-ok><i class="pi pi-check-circle" aria-hidden="true"></i><span>{{ ok() }}</span></div>
    }
    @if (pendente(); as p) {
      <app-confirmacao-com-motivo [titulo]="p.titulo" [mensagem]="p.mensagem" [rotulo]="p.rotulo" (confirmada)="confirmar($event)" (cancelada)="pendente.set(null)" />
    }
    @if (regras(); as r) {
      @if (!r.pode_publicar) {
        <div class="otz-mensagem otz-mensagem--info" role="status" data-somente-leitura><i class="pi pi-lock" aria-hidden="true"></i><span>Você pode ver tudo, mas só o administrador, ou quem ele autorizar, grava e publica.</span></div>
      }
      <section class="otz-card" aria-labelledby="rag-titulo" data-aba-agenda>
        <h2 class="otz-secao__titulo" id="rag-titulo">Regras da agenda (versão {{ r.publicada.versao }})</h2>
        <p class="otz-kpi__referencia">Valem para os clientes com a agenda ligada: é o que a IA segue ao oferecer horários, marcar, remarcar e cancelar. Publicada em {{ data(r.publicada.publicado_em) }}@if (r.publicada.publicado_por) { por {{ r.publicada.publicado_por }} } · {{ r.publicada.motivo }}</p>
        @if (r.rascunho) {
          <p class="otz-kpi__referencia" data-tem-rascunho>Rascunho salvo em {{ data(r.rascunho.atualizado_em) }}@if (r.rascunho.atualizado_por) { por {{ r.rascunho.atualizado_por }} }.</p>
        }
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="rag-texto">Texto das regras da agenda</label>
          <textarea class="otz-campo__controle rag__area" id="rag-texto" data-texto [value]="texto()" [readOnly]="!r.pode_publicar" [attr.maxlength]="r.texto_max" (input)="texto.set(valorDe($event))"></textarea>
          <span class="otz-kpi__referencia" data-contador>{{ texto().length }} de {{ r.texto_max }} caracteres</span>
        </div>
        <div class="rag__linha">
          @if (r.pode_publicar) {
            <button type="button" class="otz-botao otz-botao--secundario" data-salvar-rascunho [disabled]="ocupado()" (click)="salvarRascunho()">Salvar rascunho</button>
            @if (r.rascunho) {
              <button type="button" class="otz-botao otz-botao--secundario" data-descartar-rascunho [disabled]="ocupado()" (click)="descartarRascunho()">Descartar rascunho</button>
            }
          }
          <button type="button" class="otz-botao otz-botao--secundario" data-ver-previa [disabled]="ocupado() || !texto().trim()" (click)="verPrevia()">Ver prévia</button>
          @if (r.pode_publicar) {
            <button type="button" class="otz-botao" data-publicar [disabled]="ocupado() || !texto().trim() || texto().trim() === r.publicada.texto.trim()" (click)="pedirPublicacao()">Publicar</button>
          }
        </div>
      </section>
      @if (previa(); as pv) {
        <section class="otz-card" data-previa>
          <h2 class="otz-secao__titulo">Prévia: o que a IA recebe, na ordem</h2>
          @for (b of pv.system; track $index) {
            <pre class="rag__bloco">{{ b.text }}</pre>
          }
        </section>
      }
      <section class="otz-card" data-historico>
        <h2 class="otz-secao__titulo">Histórico de versões</h2>
        <ul class="rag__lista">
          @for (v of historico(); track v.versao) {
            <li class="rag__linha" [attr.data-versao]="v.versao">
              <span>v{{ v.versao }} · {{ data(v.publicado_em) }}@if (v.publicado_por) { · {{ v.publicado_por }} } · {{ v.motivo }}</span>
              @if (r.pode_publicar && v.versao !== r.publicada.versao) {
                <button type="button" class="otz-botao otz-botao--secundario" data-voltar (click)="pedirVoltar(v.versao)">Voltar para esta versão</button>
              }
            </li>
          }
        </ul>
      </section>
    }
  `,
})
export class RegrasDaAgendaAba {
  private readonly servico = inject(ConfiguracoesDaIaService);
  protected readonly data = dataHoraSp;
  protected readonly regras = signal<RegrasFixas | null>(null);
  protected readonly texto = signal('');
  protected readonly historico = signal<VersaoPublicada[]>([]);
  protected readonly previa = signal<PreviaDoContexto | null>(null);
  protected readonly pendente = signal<Pendencia | null>(null);
  protected readonly erro = signal('');
  protected readonly ok = signal('');
  protected readonly ocupado = signal(false);

  constructor() {
    this.carregar();
  }

  private readonly caminho = ConfiguracoesDaIaService.caminhoDasRegrasDaAgenda();

  private readonly falha = (e: unknown): void => {
    this.ocupado.set(false);
    this.erro.set(mensagemErro(e));
  };

  protected valorDe(ev: Event): string {
    return (ev.target as HTMLTextAreaElement).value;
  }

  private carregar(): void {
    this.servico.regrasDaAgenda().subscribe({
      next: (r) => {
        this.regras.set(r);
        this.texto.set(r.rascunho?.texto ?? r.publicada.texto);
      },
      error: this.falha,
    });
    this.servico.versoes(this.caminho).subscribe({ next: (v) => this.historico.set(v), error: this.falha });
  }

  private base(): number | undefined {
    const r = this.regras();
    return r ? r.publicada.versao : undefined;
  }

  protected salvarRascunho(): void {
    this.executar(this.servico.salvarRascunho<RegrasFixas>(this.caminho, { texto: this.texto(), base_versao: this.base() }), 'Rascunho salvo.', (r) => this.regras.set(r));
  }

  protected descartarRascunho(): void {
    this.executar(this.servico.descartarRascunho(this.caminho), 'Rascunho descartado.', () => this.carregar());
  }

  protected verPrevia(): void {
    this.erro.set('');
    this.servico.previa(this.caminho, { texto: this.texto() }).subscribe({ next: (p) => this.previa.set(p), error: this.falha });
  }

  protected pedirPublicacao(): void {
    this.limpar();
    this.pendente.set({
      acao: 'publicar',
      titulo: 'Publicar as regras da agenda',
      mensagem: 'Vale na hora para os clientes com a agenda ligada.\nO primeiro pedido de cada número depois disso custa um pouco mais.',
      rotulo: 'Publicar',
    });
  }

  protected pedirVoltar(versao: number): void {
    this.limpar();
    this.pendente.set({
      acao: 'voltar',
      versao,
      titulo: `Voltar para a versão ${versao}`,
      mensagem: `Publica uma versão nova com o texto da versão ${versao}. Vale na hora para os clientes com a agenda ligada.`,
      rotulo: 'Voltar para esta versão',
    });
  }

  protected confirmar(motivo: string): void {
    const p = this.pendente();
    if (!p) return;
    this.pendente.set(null);
    if (p.acao === 'publicar') {
      this.executar(this.servico.publicar(this.caminho, { texto: this.texto(), motivo, base_versao: this.base() }), 'Regras da agenda publicadas.', () => this.carregar());
    }
    else {
      this.executar(this.servico.voltar(this.caminho, p.versao ?? 0, { motivo }), `Voltou para a versão ${p.versao}: publicada como versão nova.`, () => this.carregar());
    }
  }

  private limpar(): void {
    this.erro.set('');
    this.ok.set('');
  }

  private executar<T>(chamada: Observable<T>, sucesso: string, aoTerminar: (r: T) => void): void {
    this.limpar();
    this.ocupado.set(true);
    chamada.subscribe({
      next: (r) => {
        this.ocupado.set(false);
        this.ok.set(sucesso);
        aoTerminar(r);
      },
      error: this.falha,
    });
  }
}
