import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { AgendaConfigService } from './agenda-config.service';
import { ConfiguracaoDaAgendaOut, LIMITE_DE_PROFISSIONAIS, RecursoDaAgenda, TipoDeRecurso } from './agenda.tipos';
import { AcoesDoPasso, PassoDaAgenda } from './passo-base';
import { errosDoServidor, validarNomeDaPessoa } from './validacoes-da-agenda';

interface LinhaDePessoa {
  chave: number;
  id: number | null;
  nome: string;
  erro: string | null;
}

interface LinhaDeSala extends LinhaDePessoa {
  tipo: Extract<TipoDeRecurso, 'sala' | 'equipamento'>;
}

type Modo = 'so_eu' | 'varios';
let proximaChave = 1;

const porOrdem = (a: RecursoDaAgenda, b: RecursoDaAgenda): number => a.ordem - b.ordem || a.id - b.id;

// Passo 1 (spec AG2, DAG2.8): "Só eu" usa a pessoa padrão sem mostrar o nome; "Mais de um profissional" pede os nomes. A palavra "recurso" nunca aparece.
@Component({
  selector: 'app-passo-quem-atende',
  imports: [AcoesDoPasso],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()" data-form data-passo="quem">
      <section class="otz-card" aria-labelledby="ag-quem">
        <h2 class="otz-secao__titulo" id="ag-quem">Quem atende</h2>
        <p class="otz-kpi__referencia">Se você atende sozinha, é só continuar.</p>
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="agenda-opcoes" role="radiogroup" aria-labelledby="ag-quem">
            <label class="agenda-opcao">
              <input type="radio" name="ag-modo" data-modo="so_eu" [checked]="modo() === 'so_eu'" (change)="escolherModo('so_eu')" />
              <span>Só eu</span>
            </label>
            <label class="agenda-opcao">
              <input type="radio" name="ag-modo" data-modo="varios" [checked]="modo() === 'varios'" (change)="escolherModo('varios')" />
              <span>Mais de um profissional</span>
            </label>
          </div>

          @if (modo() === 'varios') {
            <div class="agenda-opcoes" data-pessoas>
              @for (p of pessoas(); track p.chave; let i = $index) {
                <div class="agenda-item" data-pessoa>
                  <div class="agenda-linha">
                    <div class="otz-campo">
                      <label class="otz-campo__rotulo" [for]="'ag-pessoa-' + p.chave">Nome de quem atende {{ i + 1 }}</label>
                      <input
                        class="otz-campo__controle"
                        type="text"
                        [id]="'ag-pessoa-' + p.chave"
                        [value]="p.nome"
                        [attr.aria-invalid]="p.erro ? 'true' : null"
                        [attr.aria-describedby]="p.erro ? 'ag-pessoa-erro-' + p.chave : null"
                        (input)="mudarPessoa(p.chave, valorDe($event))"
                      />
                      @if (p.erro) {
                        <p class="otz-campo__erro" [id]="'ag-pessoa-erro-' + p.chave" data-erro-campo>{{ p.erro }}</p>
                      }
                    </div>
                  </div>
                  @if (pessoas().length > 1) {
                    <button type="button" class="cliente-link" data-remover-pessoa (click)="removerPessoa(p.chave)">
                      Remover {{ p.nome.trim() || 'esta pessoa' }}
                    </button>
                  }
                </div>
              }
              @if (pessoas().length < limite) {
                <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-adicionar-pessoa (click)="adicionarPessoa()">
                  Adicionar
                </button>
              }
            </div>
          }

          <label class="agenda-opcao">
            <input type="checkbox" data-tem-salas [checked]="temSalas()" (change)="alternarSalas($any($event.target).checked)" />
            <span>Temos salas ou aparelhos que limitam os horários</span>
          </label>
          @if (temSalas()) {
            <div class="agenda-opcoes" data-salas>
              @for (s of salas(); track s.chave; let i = $index) {
                <div class="agenda-item" data-sala>
                  <div class="agenda-linha">
                    <div class="otz-campo">
                      <label class="otz-campo__rotulo" [for]="'ag-sala-' + s.chave">Nome da sala ou do aparelho {{ i + 1 }}</label>
                      <input
                        class="otz-campo__controle"
                        type="text"
                        [id]="'ag-sala-' + s.chave"
                        [value]="s.nome"
                        [attr.aria-invalid]="s.erro ? 'true' : null"
                        [attr.aria-describedby]="s.erro ? 'ag-sala-erro-' + s.chave : null"
                        (input)="mudarSala(s.chave, { nome: valorDe($event) })"
                      />
                      @if (s.erro) {
                        <p class="otz-campo__erro" [id]="'ag-sala-erro-' + s.chave" data-erro-campo>{{ s.erro }}</p>
                      }
                    </div>
                    <div class="otz-campo">
                      <label class="otz-campo__rotulo" [for]="'ag-sala-tipo-' + s.chave">Tipo</label>
                      <select
                        class="otz-campo__controle"
                        [id]="'ag-sala-tipo-' + s.chave"
                        [disabled]="s.id !== null"
                        (change)="mudarSala(s.chave, { tipo: valorDe($event) === 'equipamento' ? 'equipamento' : 'sala' })"
                      >
                        <option value="sala" [selected]="s.tipo === 'sala'">Sala</option>
                        <option value="equipamento" [selected]="s.tipo === 'equipamento'">Aparelho</option>
                      </select>
                    </div>
                  </div>
                  <button type="button" class="cliente-link" data-remover-sala (click)="removerSala(s.chave)">
                    Remover {{ s.nome.trim() || 'esta sala ou aparelho' }}
                  </button>
                </div>
              }
              <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-adicionar-sala (click)="adicionarSala()">
                Adicionar sala ou aparelho
              </button>
            </div>
          }
        </fieldset>
      </section>

      @if (erroGeral(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="gravar">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      }
      @if (avisoDeSalvo()) {
        <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
          <i class="pi pi-check-circle" aria-hidden="true"></i><span>Salvo.</span>
        </div>
      }
      <app-acoes-do-passo
        [guiado]="guiado()"
        [primeiro]="primeiro()"
        [editavel]="editavel()"
        [salvando]="salvando()"
        [sujo]="sujoAgora()"
        (voltar)="voltou.emit()"
        (descartar)="descartar()"
      />
    </form>
  `,
})
export class PassoQuemAtende extends PassoDaAgenda {
  private readonly servico = inject(AgendaConfigService);

  protected readonly limite = LIMITE_DE_PROFISSIONAIS;
  protected readonly modo = signal<Modo>('so_eu');
  protected readonly pessoas = signal<LinhaDePessoa[]>([]);
  protected readonly temSalas = signal(false);
  protected readonly salas = signal<LinhaDeSala[]>([]);

  // Quem já atende (ativos, na ordem) e as salas/aparelhos ativos, como estão gravados
  private readonly gravados = computed(() => this.config().recursos);
  private readonly profissionais = computed(() => this.gravados().filter((r) => r.tipo === 'profissional').sort(porOrdem));

  protected carregar(config: ConfiguracaoDaAgendaOut): void {
    const profs = config.recursos.filter((r) => r.tipo === 'profissional').sort(porOrdem);
    const ativos = profs.filter((r) => r.ativo);
    this.modo.set(ativos.length > 1 ? 'varios' : 'so_eu');
    this.pessoas.set(ativos.length > 1 ? ativos.map((r) => ({ chave: proximaChave++, id: r.id, nome: r.nome, erro: null })) : []);
    const salas = config.recursos.filter((r) => r.tipo !== 'profissional' && r.ativo).sort(porOrdem);
    this.temSalas.set(salas.length > 0);
    this.salas.set(
      salas.map((r) => ({ chave: proximaChave++, id: r.id, nome: r.nome, tipo: r.tipo as LinhaDeSala['tipo'], erro: null })),
    );
  }

  protected fotografiaAtual(): string {
    return JSON.stringify([
      this.modo(),
      this.modo() === 'varios' ? this.pessoas().map((p) => [p.id, p.nome]) : [],
      this.temSalas() ? this.salas().map((s) => [s.id, s.nome, s.tipo]) : [],
    ]);
  }

  descartar(): void {
    this.carregar(this.config());
    this.fixarGravado();
    this.erroGeral.set(null);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected escolherModo(modo: Modo): void {
    if (modo === this.modo()) return;
    this.modo.set(modo);
    if (modo === 'varios' && this.pessoas().length === 0) {
      // A primeira linha é a pessoa padrão (mesmo id: o histórico continua ligado a ela), com o nome em branco para a pessoa digitar
      const padrao = this.profissionais().find((r) => r.ativo) ?? this.profissionais()[0];
      this.pessoas.set([
        { chave: proximaChave++, id: padrao?.id ?? null, nome: '', erro: null },
        { chave: proximaChave++, id: null, nome: '', erro: null },
      ]);
    }
  }

  protected mudarPessoa(chave: number, nome: string): void {
    this.pessoas.update((l) => l.map((p) => (p.chave === chave ? { ...p, nome, erro: null } : p)));
  }

  protected adicionarPessoa(): void {
    this.pessoas.update((l) => [...l, { chave: proximaChave++, id: null, nome: '', erro: null }]);
  }

  protected removerPessoa(chave: number): void {
    this.pessoas.update((l) => l.filter((p) => p.chave !== chave));
  }

  protected alternarSalas(ligado: boolean): void {
    this.temSalas.set(ligado);
    if (ligado && this.salas().length === 0) this.adicionarSala();
  }

  protected adicionarSala(): void {
    this.salas.update((l) => [...l, { chave: proximaChave++, id: null, nome: '', tipo: 'sala', erro: null }]);
  }

  protected mudarSala(chave: number, parte: Partial<LinhaDeSala>): void {
    this.salas.update((l) => l.map((s) => (s.chave === chave ? { ...s, ...parte, erro: null } : s)));
  }

  protected removerSala(chave: number): void {
    this.salas.update((l) => l.filter((s) => s.chave !== chave));
  }

  // Confere o que dá para conferir sem o servidor e marca o erro na linha certa
  private conferir(): boolean {
    let ok = true;
    if (this.modo() === 'varios') {
      this.pessoas.update((l) =>
        l.map((p) => {
          const erro = validarNomeDaPessoa(p.nome);
          if (erro) ok = false;
          return { ...p, erro };
        }),
      );
    }
    if (this.temSalas()) {
      if (this.salas().length === 0) {
        this.erroGeral.set('Adicione uma sala ou um aparelho, ou desmarque a opção.');
        ok = false;
      }
      this.salas.update((l) =>
        l.map((s) => {
          const erro = validarNomeDaPessoa(s.nome, 'o nome da sala ou do aparelho');
          if (erro) ok = false;
          return { ...s, erro };
        }),
      );
    }
    return ok;
  }

  protected async gravar(): Promise<boolean> {
    if (!this.conferir()) return false;
    const recursos = this.config().recursos;
    const ativosAgora = (tipo: 'profissional' | 'sala'): RecursoDaAgenda[] =>
      recursos.filter((r) => r.ativo && (tipo === 'profissional' ? r.tipo === 'profissional' : r.tipo !== 'profissional')).sort(porOrdem);

    // O que sai: ativos que não estão mais na lista (nunca se apaga, só se desativa)
    const idsDasPessoas = new Set(this.pessoas().map((p) => p.id));
    const idsDasSalas = new Set(this.salas().map((s) => s.id));
    const profAtivos = ativosAgora('profissional');
    const saem: RecursoDaAgenda[] = [
      ...(this.modo() === 'varios' ? profAtivos.filter((r) => !idsDasPessoas.has(r.id)) : profAtivos.slice(1)),
      ...ativosAgora('sala').filter((r) => !this.temSalas() || !idsDasSalas.has(r.id)),
    ];
    for (const r of saem) {
      if (r.compromissos_futuros > 0 && !(await this.perguntarDesativar(r.nome, r.compromissos_futuros))) return false;
    }

    let falhou = false;
    // Primeiro cria e renomeia, depois desativa: a agenda nunca fica sem ninguém que atende (DAG2.9)
    if (this.modo() === 'varios') {
      for (const [i, p] of this.pessoas().entries()) {
        const corpo = { tipo: 'profissional' as const, nome: p.nome.trim(), ordem: i, ativo: true };
        const antigo = recursos.find((r) => r.id === p.id);
        if (antigo && antigo.nome === corpo.nome && antigo.ordem === i && antigo.ativo) continue;
        falhou = !(await this.gravarLinha(p, corpo, (chave, parte) => this.pessoas.update((l) => l.map((x) => (x.chave === chave ? { ...x, ...parte } : x))))) || falhou;
      }
    }
    if (this.temSalas()) {
      for (const [i, s] of this.salas().entries()) {
        const corpo = { tipo: s.tipo, nome: s.nome.trim(), ordem: i, ativo: true };
        const antigo = recursos.find((r) => r.id === s.id);
        if (antigo && antigo.nome === corpo.nome && antigo.tipo === s.tipo && antigo.ordem === i && antigo.ativo) continue;
        falhou = !(await this.gravarLinha(s, corpo, (chave, parte) => this.salas.update((l) => l.map((x) => (x.chave === chave ? { ...x, ...parte } : x))))) || falhou;
      }
    }
    if (falhou) return false;
    for (const r of saem) {
      try {
        await firstValueFrom(this.servico.gravarRecurso(r.id, { tipo: r.tipo, nome: r.nome, ordem: r.ordem, ativo: false }));
      } catch (e) {
        this.erroGeral.set(this.mensagemDe(errosDoServidor(e, mensagemErro(e, 'Não foi possível salvar. Tente de novo.'))));
        return false;
      }
    }
    return true;
  }

  // Grava uma linha (POST sem id, PUT com id); o id volta para a linha, e o 422 fica no campo dela
  private async gravarLinha(
    linha: LinhaDePessoa,
    corpo: { tipo: TipoDeRecurso; nome: string; ordem: number; ativo: boolean },
    atualizar: (chave: number, parte: { id?: number; erro?: string | null }) => void,
  ): Promise<boolean> {
    try {
      const salvo = await firstValueFrom(
        linha.id === null ? this.servico.criarRecurso(corpo) : this.servico.gravarRecurso(linha.id, corpo),
      );
      atualizar(linha.chave, { id: salvo.id });
      return true;
    } catch (e) {
      const erros = errosDoServidor(e, 'Não foi possível salvar. Tente de novo.');
      const texto = this.mensagemDe(erros);
      atualizar(linha.chave, { erro: texto });
      return false;
    }
  }
}
