import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { mensagemErro } from '../../shared/erro';
import { ConfirmacaoComMotivo } from '../confirmacao-com-motivo';
import { AcessosDoCliente, AcessosDoClienteService, ClienteDaLista, FuncaoExtra } from './acessos-do-cliente.service';

// O que a equipe pediu e está esperando o motivo
interface Pendente {
  funcao: FuncaoExtra;
  ligada: boolean;
  limite: number | null;
}

// Spec O, O5 (D5): Administração > Acessos do cliente. Por cliente, as funções extras com liga/desliga (ou o limite numérico), todas desligadas por padrão, cada mudança com motivo
// (3 a 500 caracteres), quem e quando. Quem libera é só a equipe: o servidor recusa o usuário do cliente e a sessão de acesso. Nada aqui guarda dado do cliente além do que a tela mostra.
@Component({
  selector: 'app-acessos-do-cliente-page',
  imports: [DatePipe, RouterLink, ConfirmacaoComMotivo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .acessos__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .acessos__item {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
    }
    .acessos__topo {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-md);
    }
    .acessos__limite {
      display: flex;
      flex-wrap: wrap;
      align-items: end;
      gap: var(--otz-space-sm);
    }
    .acessos__historico {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-xs);
      margin: 0;
      padding: 0;
      list-style: none;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Acessos do cliente</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          As funções extras que cada cliente usa só depois que a equipe libera. Toda função começa desligada; ligar ou desligar sempre pede o motivo e fica registrado.
        </p>
      </div>
      @if (clienteId(); as id) {
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', id]" data-voltar-a-ficha>Voltar à ficha</a>
        </div>
      }
    </header>

    <section class="otz-card" aria-label="Cliente">
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="acessos-cliente">Cliente</label>
        <select class="otz-campo__controle" id="acessos-cliente" data-cliente (change)="escolher($any($event.target).value)">
          <option value="" [selected]="clienteId() === null">Escolha o cliente</option>
          @for (c of clientes(); track c.id) {
            <option [value]="c.id" [selected]="clienteId() === c.id">{{ nomeDoCliente(c.nome) }}</option>
          }
        </select>
      </div>
      @if (erroDaLista(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-lista>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
    </section>

    @if (clienteId() !== null) {
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (carregando()) {
        <p role="status" data-carregando>Carregando os acessos…</p>
      } @else if (dados(); as d) {
        <section class="otz-card" aria-labelledby="acessos-funcoes" data-bloco="funcoes">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="acessos-funcoes">Funções extras</h2></div>
          <ul class="acessos__lista" data-funcoes>
            @for (f of d.funcoes; track f.funcao) {
              <li class="acessos__item" [attr.data-funcao]="f.funcao" [attr.data-ligada]="f.ligada">
                <div class="acessos__topo">
                  <strong>{{ f.rotulo }}</strong>
                  @if (f.tipo === 'liga') {
                    <span class="otz-tag otz-tag--pequena" [class.otz-tag--concluido]="f.ligada" [class.otz-tag--neutra]="!f.ligada" data-estado>
                      {{ f.ligada ? 'Liberada' : 'Desligada' }}
                    </span>
                  } @else {
                    <span class="otz-tag otz-tag--pequena otz-tag--neutra" data-estado>Limite: {{ f.limite }}</span>
                  }
                </div>
                <p class="otz-campo__ajuda">{{ f.descricao }}</p>
                @if (f.em; as quando) {
                  <p class="otz-campo__ajuda" data-ultimo>
                    Última mudança por {{ f.por ?? 'alguém da equipe' }} em {{ quando | date: 'dd/MM/yyyy HH:mm' }}. Motivo: {{ f.motivo }}
                  </p>
                } @else {
                  <p class="otz-campo__ajuda" data-ultimo>Nunca foi mexida: está no padrão.</p>
                }
                @if (f.tipo === 'liga') {
                  <div class="otz-secao__acoes">
                    <button type="button" class="otz-botao" [class.otz-botao--secundario]="f.ligada" data-acao="alternar" [disabled]="pendente() !== null || salvando()"
                      (click)="pedirLiga(f)">
                      {{ f.ligada ? 'Desligar' : 'Liberar' }}
                    </button>
                  </div>
                } @else {
                  <div class="acessos__limite">
                    <div class="otz-campo">
                      <label class="otz-campo__rotulo" [for]="'limite-' + f.funcao">Novo limite (de 1 a {{ f.maximo }})</label>
                      <input class="otz-campo__controle" type="number" min="1" [max]="f.maximo" [id]="'limite-' + f.funcao" data-limite
                        [value]="limiteDigitado(f)" (input)="digitar(f.funcao, $any($event.target).value)" />
                    </div>
                    <button type="button" class="otz-botao" data-acao="ajustar-limite" [disabled]="!limiteValido(f) || pendente() !== null || salvando()"
                      (click)="pedirLimite(f)">
                      Ajustar o limite
                    </button>
                  </div>
                }
              </li>
            }
          </ul>
          @if (pendente(); as p) {
            <app-confirmacao-com-motivo
              [titulo]="tituloDaConfirmacao(p)"
              [mensagem]="mensagemDaConfirmacao(p)"
              [rotulo]="p.funcao.tipo === 'limite' ? 'Ajustar o limite' : p.ligada ? 'Liberar' : 'Desligar'"
              [perigo]="p.funcao.tipo === 'liga' && !p.ligada"
              (confirmada)="confirmar($event)"
              (cancelada)="pendente.set(null)"
            />
          }
        </section>

        <section class="otz-card" aria-labelledby="acessos-historico" data-bloco="historico">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="acessos-historico">Histórico</h2></div>
          @if (d.historico.length) {
            <ul class="acessos__historico" data-historico>
              @for (h of d.historico; track $index) {
                <li data-mudanca>
                  <strong>{{ h.rotulo }}</strong>: {{ descreverMudanca(h.limite, h.ligada) }}, por {{ h.por ?? 'alguém da equipe' }} em
                  {{ h.em | date: 'dd/MM/yyyy HH:mm' }}. Motivo: {{ h.motivo }}
                </li>
              }
            </ul>
          } @else {
            <p data-sem-historico>Nenhuma mudança ainda: o cliente está só com o que o plano dele traz.</p>
          }
        </section>
      }
    }
  `,
})
export class AcessosDoClientePage implements OnInit {
  private readonly servico = inject(AcessosDoClienteService);
  private readonly rota = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly clientes = signal<ClienteDaLista[]>([]);
  protected readonly erroDaLista = signal<string | null>(null);
  protected readonly clienteId = signal<number | null>(null);
  protected readonly dados = signal<AcessosDoCliente | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly salvando = signal(false);
  protected readonly pendente = signal<Pendente | null>(null);
  private readonly digitados = signal<Record<string, string>>({});
  // Só a resposta da carga mais recente vale: trocar de cliente descarta a anterior
  private carga = 0;

  ngOnInit(): void {
    this.servico
      .clientes()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (lista) => this.clientes.set(lista),
        error: (e: unknown) => this.erroDaLista.set(mensagemErro(e, 'Não foi possível carregar a lista de clientes.')),
      });
    this.rota.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((p) => {
      const id = Number(p.get('id'));
      this.abrir(Number.isSafeInteger(id) && id > 0 ? id : null);
    });
  }

  protected escolher(valor: string): void {
    const id = Number(valor);
    void this.router.navigate(Number.isSafeInteger(id) && id > 0 ? ['/equipe/acessos', id] : ['/equipe/acessos']);
  }

  private abrir(id: number | null): void {
    this.clienteId.set(id);
    this.dados.set(null);
    this.erro.set(null);
    this.pendente.set(null);
    this.digitados.set({});
    if (id === null) return;
    this.recarregar(id);
  }

  private recarregar(id: number): void {
    const minha = ++this.carga;
    this.carregando.set(true);
    this.servico
      .acessos(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (d) => {
          if (minha !== this.carga) return;
          this.dados.set(d);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          if (minha !== this.carga) return;
          this.carregando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível carregar os acessos deste cliente.'));
        },
      });
  }

  protected pedirLiga(f: FuncaoExtra): void {
    this.erro.set(null);
    this.pendente.set({ funcao: f, ligada: !f.ligada, limite: null });
  }

  protected digitar(funcao: string, valor: string): void {
    this.digitados.update((d) => ({ ...d, [funcao]: valor }));
  }

  protected limiteDigitado(f: FuncaoExtra): string {
    return this.digitados()[f.funcao] ?? String(f.limite ?? f.padrao);
  }

  private limiteDe(f: FuncaoExtra): number {
    return Number(this.limiteDigitado(f));
  }

  protected limiteValido(f: FuncaoExtra): boolean {
    const n = this.limiteDe(f);
    return Number.isInteger(n) && n >= 1 && n <= (f.maximo ?? 1) && n !== f.limite;
  }

  protected pedirLimite(f: FuncaoExtra): void {
    if (!this.limiteValido(f)) return;
    this.erro.set(null);
    this.pendente.set({ funcao: f, ligada: true, limite: this.limiteDe(f) });
  }

  protected tituloDaConfirmacao(p: Pendente): string {
    if (p.funcao.tipo === 'limite') return `Ajustar o limite de ${p.funcao.rotulo}?`;
    return p.ligada ? `Liberar ${p.funcao.rotulo}?` : `Desligar ${p.funcao.rotulo}?`;
  }

  protected mensagemDaConfirmacao(p: Pendente): string {
    if (p.funcao.tipo === 'limite') return `O limite passa de ${p.funcao.limite} para ${p.limite}. A mudança fica registrada com o motivo, o seu nome e a hora.`;
    return p.ligada
      ? 'O item aparece no painel do cliente e as telas passam a aceitar o usuário dele. A mudança fica registrada com o motivo, o seu nome e a hora.'
      : 'O item some do painel do cliente e as telas passam a recusar o usuário dele, mesmo pelo endereço. A mudança fica registrada com o motivo, o seu nome e a hora.';
  }

  protected descreverMudanca(limite: number | null, ligada: boolean): string {
    if (limite !== null) return `limite ${limite}`;
    return ligada ? 'liberada' : 'desligada';
  }

  protected confirmar(motivo: string): void {
    const p = this.pendente();
    const id = this.clienteId();
    if (!p || id === null || this.salvando()) return;
    this.salvando.set(true);
    const pedido =
      p.funcao.tipo === 'limite' && p.limite !== null
        ? this.servico.ajustarLimite(id, p.funcao.funcao, p.limite, motivo)
        : this.servico.ligar(id, p.funcao.funcao, p.ligada, motivo);
    pedido.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.salvando.set(false);
        this.pendente.set(null);
        this.digitados.set({});
        if (this.clienteId() === id) this.recarregar(id);
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.pendente.set(null);
        this.erro.set(mensagemErro(e, 'Não foi possível salvar a mudança.'));
      },
    });
  }
}
