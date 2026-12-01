import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { AgendaConfigService } from './agenda-config.service';
import { ConfiguracaoDaAgendaOut, DURACAO_MAXIMA, DURACAO_MINIMA, DURACOES_DO_SERVICO } from './agenda.tipos';
import { LinhaDeServico, chaveDoServico, corpoDoServico, linhaDoServico, linhaNova, numeroOuNulo } from './linha-de-servico';
import { AcoesDoPasso, PassoDaAgenda } from './passo-base';
import { ServicoAvancado } from './servico-avancado';
import { SugestaoDeServicos } from './sugestao-de-servicos';
import { errosDoServidor, validarServico } from './validacoes-da-agenda';

const OUTRA = 'outra';
const CAMPOS_DA_LINHA = ['nome', 'duracao_min', 'pausa_inicio_min', 'pausa_min', 'intervalo_depois_min', 'nota_para_ia'];

// O que o servidor recusou num campo que a linha não mostra (quem faz, sala, ativo) vira a mensagem da linha
function deLinha(erros: Record<string, string>): Record<string, string> {
  const saida: Record<string, string> = {};
  for (const [campo, msg] of Object.entries(erros)) {
    const chave = CAMPOS_DA_LINHA.includes(campo) ? campo : '_';
    saida[chave] = saida[chave] ? `${saida[chave]} ${msg}` : msg;
  }
  return saida;
}

// Passo 2 (spec AG2, DAG2.10): linhas de nome e duração; "Mais opções" por linha. Só este passo pede digitação para quem atende sozinha.
@Component({
  selector: 'app-passo-servicos',
  imports: [AcoesDoPasso, ServicoAvancado, SugestaoDeServicos],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css'],
  template: `
    <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()" data-form data-passo="servicos">
      <section class="otz-card" aria-labelledby="ag-servicos">
        <h2 class="otz-secao__titulo" id="ag-servicos">Serviços</h2>
        <p class="otz-kpi__referencia">O que você oferece e quanto tempo dura cada um.</p>
        <fieldset class="agenda-campos" [disabled]="!editavel()">
          <div class="agenda-opcoes" data-servicos>
            @for (l of linhas(); track l.chave; let i = $index) {
              <div class="agenda-item" [class.agenda-item--desativado]="!l.ativo" data-servico [attr.data-ativo]="l.ativo">
                <div class="agenda-linha">
                  <div class="otz-campo">
                    <label class="otz-campo__rotulo" [for]="'ag-s' + l.chave + '-nome'">Nome do serviço {{ i + 1 }}</label>
                    <input
                      class="otz-campo__controle"
                      type="text"
                      [id]="'ag-s' + l.chave + '-nome'"
                      data-campo="nome"
                      [value]="l.nome"
                      [attr.aria-invalid]="l.erros['nome'] ? 'true' : null"
                      [attr.aria-describedby]="l.erros['nome'] ? 'ag-s' + l.chave + '-nome-erro' : null"
                      (input)="mudar(l.chave, { nome: valorDe($event) })"
                    />
                    @if (l.erros['nome']; as msg) {
                      <p class="otz-campo__erro" [id]="'ag-s' + l.chave + '-nome-erro'" data-erro-campo>{{ msg }}</p>
                    }
                  </div>
                  <div class="otz-campo">
                    <label class="otz-campo__rotulo" [for]="'ag-s' + l.chave + '-duracao'">Duração do serviço {{ i + 1 }}</label>
                    <select
                      class="otz-campo__controle"
                      [id]="'ag-s' + l.chave + '-duracao'"
                      data-campo="duracao_min"
                      [attr.aria-invalid]="l.erros['duracao_min'] && !l.outra ? 'true' : null"
                      [attr.aria-describedby]="l.erros['duracao_min'] ? 'ag-s' + l.chave + '-duracao-erro' : null"
                      (change)="escolherDuracao(l.chave, valorDe($event))"
                    >
                      <option value="" [selected]="l.duracao === null && !l.outra">Escolha</option>
                      @for (d of duracoes; track d) {
                        <option [value]="d" [selected]="!l.outra && l.duracao === d">{{ rotuloDaDuracao(d) }}</option>
                      }
                      <option value="outra" [selected]="l.outra">Outra</option>
                    </select>
                    @if (l.outra) {
                      <input
                        class="otz-campo__controle"
                        type="number"
                        inputmode="numeric"
                        [attr.min]="minimo"
                        [attr.max]="maximo"
                        [attr.aria-label]="'Duração em minutos do serviço ' + (i + 1)"
                        data-campo="duracao_outra"
                        [attr.aria-invalid]="l.erros['duracao_min'] ? 'true' : null"
                        [attr.aria-describedby]="l.erros['duracao_min'] ? 'ag-s' + l.chave + '-duracao-erro' : null"
                        [value]="l.duracao ?? ''"
                        (input)="mudar(l.chave, { duracao: numeroDe($event) })"
                      />
                    }
                    @if (l.erros['duracao_min']; as msg) {
                      <p class="otz-campo__erro" [id]="'ag-s' + l.chave + '-duracao-erro'" data-erro-campo>{{ msg }}</p>
                    }
                  </div>
                </div>
                @if (l.erros['_']; as msg) {
                  <p class="otz-campo__erro" role="alert" data-erro-linha>{{ msg }}</p>
                }
                @if (l.ativo) {
                  <div class="cliente-acoes">
                    <button
                      type="button"
                      class="cliente-link"
                      data-mais-opcoes
                      [attr.aria-expanded]="l.aberto"
                      [attr.aria-controls]="'ag-s' + l.chave + '-opcoes'"
                      (click)="mudar(l.chave, { aberto: !l.aberto }, false)"
                    >
                      {{ l.aberto ? 'Menos opções' : 'Mais opções' }}
                    </button>
                    <button type="button" class="cliente-link" data-desativar (click)="desativar(l.chave)">
                      {{ l.id === null ? 'Remover' : 'Desativar' }} {{ l.nome.trim() || 'serviço' }}
                    </button>
                  </div>
                  @if (l.aberto) {
                    <div [id]="'ag-s' + l.chave + '-opcoes'">
                      <app-servico-avancado
                        [linha]="l"
                        [profissionais]="profissionaisAtivos()"
                        [salas]="salasAtivas()"
                        (mudou)="mudar(l.chave, $event)"
                      />
                    </div>
                  }
                } @else {
                  <p class="otz-kpi__referencia">Desativado: a IA não oferece horários deste serviço.</p>
                  <button type="button" class="cliente-link" data-reativar (click)="reativar(l.chave)">Reativar {{ l.nome }}</button>
                }
              </div>
            }
          </div>
          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-adicionar-servico (click)="adicionar()">
            Adicionar serviço
          </button>
          <app-sugestao-de-servicos (escolhidos)="adicionarSugeridos($event)" />
        </fieldset>
        @if (erroDoPasso(); as msg) {
          <p class="otz-campo__erro" role="alert" data-erro-passo>{{ msg }}</p>
        }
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
export class PassoServicos extends PassoDaAgenda {
  private readonly servico = inject(AgendaConfigService);

  protected readonly duracoes = DURACOES_DO_SERVICO;
  protected readonly minimo = DURACAO_MINIMA;
  protected readonly maximo = DURACAO_MAXIMA;
  protected readonly linhas = signal<LinhaDeServico[]>([]);
  protected readonly erroDoPasso = signal<string | null>(null);

  protected readonly profissionaisAtivos = computed(() => this.config().recursos.filter((r) => r.tipo === 'profissional' && r.ativo));
  protected readonly salasAtivas = computed(() => this.config().recursos.filter((r) => r.tipo !== 'profissional' && r.ativo));

  protected carregar(config: ConfiguracaoDaAgendaOut): void {
    this.linhas.set(config.servicos.map((s) => linhaDoServico(s, DURACOES_DO_SERVICO)));
    this.erroDoPasso.set(null);
  }

  protected fotografiaAtual(): string {
    return JSON.stringify(this.linhas().map(chaveDoServico));
  }

  descartar(): void {
    this.carregar(this.config());
    this.fixarGravado();
    this.erroGeral.set(null);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected numeroDe(evento: Event): number | null {
    return numeroOuNulo(this.valorDe(evento));
  }

  protected rotuloDaDuracao(min: number): string {
    if (min < 60) return `${min} min`;
    const h = Math.floor(min / 60);
    const m = min % 60;
    return m ? `${h} h ${m} min` : `${h} h`;
  }

  // A mudança limpa o erro do campo que a pessoa está corrigindo (os outros ficam até a próxima conferência)
  protected mudar(chave: number, parte: Partial<LinhaDeServico>, limpar = true): void {
    this.linhas.update((l) =>
      l.map((x) => {
        if (x.chave !== chave) return x;
        const novo = { ...x, ...parte };
        if (limpar) novo.erros = {};
        return novo;
      }),
    );
  }

  protected escolherDuracao(chave: number, valor: string): void {
    if (valor === OUTRA) this.mudar(chave, { outra: true, duracao: null });
    else this.mudar(chave, { outra: false, duracao: valor === '' ? null : Number(valor) });
  }

  protected adicionar(): void {
    this.linhas.update((l) => [...l, linhaNova()]);
  }

  // Os marcados viram linhas novas, sem duração: só vão ao banco quando a pessoa preencher e salvar (CAG2.6)
  protected adicionarSugeridos(nomes: string[]): void {
    this.linhas.update((l) => [...l, ...nomes.map((n) => linhaNova(n))]);
  }

  protected async desativar(chave: number): Promise<void> {
    const linha = this.linhas().find((l) => l.chave === chave);
    if (!linha) return;
    if (linha.id === null) {
      this.linhas.update((l) => l.filter((x) => x.chave !== chave));
      return;
    }
    if (linha.futuros > 0 && !(await this.perguntarDesativar(linha.nome, linha.futuros))) return;
    this.mudar(chave, { ativo: false, aberto: false }, false);
  }

  protected reativar(chave: number): void {
    this.mudar(chave, { ativo: true }, false);
  }

  protected async gravar(): Promise<boolean> {
    this.erroDoPasso.set(null);
    // Confere tudo antes: nada é gravado se alguma linha ativa está errada
    let ok = true;
    this.linhas.update((ls) =>
      ls.map((l) => {
        if (!l.ativo) return l;
        const erros = validarServico(l);
        if (Object.keys(erros).length) ok = false;
        return { ...l, erros, aberto: l.aberto || ['pausa_inicio_min', 'pausa_min', 'intervalo_depois_min', 'nota_para_ia'].some((c) => erros[c]) };
      }),
    );
    if (!ok) return false;
    if (this.guiado() && !this.linhas().some((l) => l.ativo)) {
      this.erroDoPasso.set('Cadastre pelo menos um serviço para continuar.');
      return false;
    }

    const originais = new Map(this.config().servicos.map((s) => [s.id, chaveDoServico(linhaDoServico(s, DURACOES_DO_SERVICO))]));
    let falhou = false;
    for (const l of this.linhas()) {
      if (l.id === null && !l.ativo) continue;
      if (l.id !== null && originais.get(l.id) === chaveDoServico(l)) continue;
      // Desativado sem outra mudança: só o ativo importa, o resto não é conferido
      try {
        const corpo = corpoDoServico(l);
        const salvo = await firstValueFrom(l.id === null ? this.servico.criarServico(corpo) : this.servico.gravarServico(l.id, corpo));
        this.linhas.update((ls) => ls.map((x) => (x.chave === l.chave ? { ...x, id: salvo.id } : x)));
      } catch (e) {
        falhou = true;
        const erros = deLinha(errosDoServidor(e, mensagemErro(e, 'Não foi possível salvar este serviço. Tente de novo.')));
        this.linhas.update((ls) =>
          ls.map((x) =>
            x.chave === l.chave
              ? {
                  ...x,
                  erros,
                  aberto: x.aberto || ['pausa_inicio_min', 'pausa_min', 'intervalo_depois_min', 'nota_para_ia', 'recurso_ids'].some((c) => erros[c]),
                }
              : x,
          ),
        );
      }
    }
    return !falhou;
  }
}
