import { ChangeDetectionStrategy, Component, OnDestroy } from '@angular/core';
import { BaseDoBloco } from './bloco-de-dados';
import { CampoDeDados } from './campo-de-dados';
import { BlocoDeDados, CampoCadastral } from './dados-cadastrais';

// Minha conta, "Dados do negócio" (spec D, D2.3): o nome do negócio. Todo usuário da conta vê; só o responsável edita.
// O segmento (só leitura, vem do cadastro) não entra: nenhuma rota do cliente o devolve (pendência da spec D2).
@Component({
  selector: 'app-dados-do-negocio',
  imports: [CampoDeDados],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cliente.css', './dados-cadastrais.css'],
  template: `
    <section class="cliente-secao" aria-labelledby="secao-negocio" data-secao="negocio">
      <h2 class="cliente-secao__titulo" id="secao-negocio">Dados do negócio</h2>
      <div class="otz-card" data-bloco="negocio">
        @if (!editando()) {
          @if (salvo()) {
            <div class="otz-mensagem otz-mensagem--sucesso" role="status" data-salvo>
              <i class="pi pi-check-circle" aria-hidden="true"></i><span>Dados salvos.</span>
            </div>
          }
          <dl class="dados-lista" data-leitura>
            <dt>Nome do negócio</dt>
            <dd data-valor="nome_do_negocio">{{ dados().nome_do_negocio || '—' }}</dd>
          </dl>
          @if (faltantes().length) {
            <div class="dados-faltam-linha">
              <p class="dados-faltam" data-faltam>Faltam: {{ faltantes().join(', ') }}</p>
              @if (podeEditar()) {
                <button
                  type="button"
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  data-completar
                  [disabled]="outroAberto()"
                  (click)="editar()"
                >
                  Completar
                </button>
              } @else if (emVerComo()) {
                <!-- O "ver como" não edita os dados do cliente: a equipe faz isso pela ficha dele (U5, lote 7, U21b) -->
                <span class="otz-kpi__referencia" data-faltam-equipe>A equipe edita estes dados pela ficha do cliente.</span>
              }
            </div>
          }
          @if (podeEditar()) {
            <div class="otz-secao__acoes">
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-editar
                [disabled]="outroAberto()"
                (click)="editar()"
              >
                Editar
              </button>
            </div>
          } @else if (emVerComo()) {
            <!-- Spec U5 lote 3, U8: no "ver como" a edição dos dados cadastrais segue bloqueada (spec D, CAD2.8); no lugar do botão, o motivo -->
            <p class="otz-kpi__referencia" data-sem-edicao>A equipe edita estes dados pela ficha do cliente.</p>
          }
        } @else {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); salvar()" data-edicao>
            @if (erroGeral(); as e) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-geral>
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
              </div>
            }
            <app-campo-de-dados
              chave="negocio-nome"
              campo="nome_do_negocio"
              rotulo="Nome do negócio"
              autocompletar="organization"
              [maximo]="120"
              [valor]="valor('nome_do_negocio')"
              [erro]="erroDe('nome_do_negocio')"
              (alterou)="definir('nome_do_negocio', $event)"
            />
            <div class="otz-secao__acoes">
              <button type="submit" class="otz-botao cliente-alvo" data-salvar [disabled]="salvando()">
                {{ salvando() ? 'Salvando…' : 'Salvar' }}
              </button>
              <button
                type="button"
                class="otz-botao otz-botao--secundario cliente-alvo"
                data-cancelar
                (click)="cancelar()"
              >
                Cancelar
              </button>
            </div>
          </form>
        }
        @if (atualizadoEm(); as quando) {
          <p class="otz-kpi__referencia dados-rodape" data-atualizado>Atualizado em {{ quando }}</p>
        }
      </div>
    </section>
  `,
})
export class DadosDoNegocio extends BaseDoBloco implements OnDestroy {
  protected readonly bloco: BlocoDeDados = 'negocio';

  protected paraEdicao(_campo: CampoCadastral, salvo: string): string {
    return salvo;
  }
  protected paraEnvio(_campo: CampoCadastral, texto: string): string {
    return texto;
  }
  protected validar(): Partial<Record<CampoCadastral, string>> {
    return {};
  }

  ngOnDestroy(): void {
    this.fechar();
  }
}
