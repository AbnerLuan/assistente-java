package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * Spec X, lote 6 (X20; CAX20.1, CAX20.2, CAX20.4, CAX20.8 e CAX20.9): a equipe marca e desmarca a conta de teste pela rota, a lista e a ficha trazem a marca e ficam sem o dia do teste, a conta marcada sai
 * do "esperando a equipe", da contagem das bases em bloco único e de "aprovados na semana", e continua com os selos de atenção e com a situação {@code ativo}. B é a conta que se marca, C a de
 * controle (igual a B em tudo). Dados sintéticos, sem rede. Hoje é quinta 15/10/2026 14:30.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ContaDeTesteNaEquipeTest extends BaseDoSuporte {

	private static final long C = 3;

	@Autowired
	private FotografiaDosClientes fotografia;
	private long membro;

	@BeforeEach
	void cenario() {
		criarCliente(C, "Clinica Sintetica C", "ativo");
		membro = criarMembro("quem.marca");
		for (long cliente : new long[]{B, C}) {
			// Aprovadas há 3 dias (dia 3 do teste, dentro da semana de "aprovados na semana"), pelo autocadastro; a assinatura nasce junto, sem fim de teste gravado
			naCamada("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (" + cliente
					+ ", 1, 'estetica', 'autocadastro', '2026-10-01T10:00:00-03:00', '2026-10-12T10:00:00-03:00')");
			numero(cliente, cliente * 10 + 1, "desconectado", "2026-10-15T10:00:00");
			// Uma conversa esperando a equipe (passada às 13:50) e uma base em bloco único
			conversaComMensagens(cliente, cliente * 100 + 1, cliente * 10 + 1, "55000000" + cliente + "01@s.whatsapp.net", "2026-10-15T13:50:00");
			semear(cliente,
					"INSERT INTO atendimento_conversa (conversa_id, estado, aguardando_humano_desde, atualizado_em) VALUES (" + (cliente * 100 + 1)
							+ ", 'humano', '2026-10-15T13:50:00', now())",
					"INSERT INTO atendimento_config (numero_id, ia_base, papel, atualizado_em) VALUES (" + (cliente * 10 + 1)
							+ ", 'texto solto da base de teste', 'atendimento', now())");
		}
		ForaDoContexto.chamar(fotografia::voltar);
	}

	private static String rota(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/conta-de-teste";
	}

	private int marcar(long cliente, String corpo) {
		return status(pedirFora("PUT", rota(cliente), tokenDoDonoDaEquipe(), corpo));
	}

	private void marcarB() {
		assertThat(marcar(B, "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\"}")).isEqualTo(200);
		ForaDoContexto.chamar(fotografia::voltar);
	}

	private JsonNode ficha(long cliente) {
		var r = obterFora(LISTA + "/" + cliente, tokenDoDonoDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private JsonNode daLista(long cliente) {
		var r = obterFora(LISTA, tokenDoDonoDaEquipe());
		for (JsonNode item : corpo(r)) {
			if (item.get("id").asLong() == cliente) {
				return item;
			}
		}
		throw new AssertionError("o cliente " + cliente + " não está na lista");
	}

	private JsonNode esperando() {
		var r = obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cax20_1_marcar_exige_motivo_e_corpo_valido() {
		assertThat(marcar(B, "{\"conta_de_teste\":true}")).as("sem motivo").isEqualTo(422);
		assertThat(marcar(B, "{\"conta_de_teste\":true,\"motivo\":\"ab\"}")).as("motivo curto").isEqualTo(422);
		assertThat(marcar(B, "{\"conta_de_teste\":true,\"motivo\":\"" + "x".repeat(501) + "\"}")).as("motivo longo").isEqualTo(422);
		assertThat(marcar(B, "{\"motivo\":\"conta de demonstração\"}")).as("sem a marca").isEqualTo(422);
		assertThat(marcar(B, "{\"conta_de_teste\":\"sim\",\"motivo\":\"conta de demonstração\"}")).as("marca que não é booleana").isEqualTo(422);
		assertThat(marcar(B, "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\",\"outra\":1}")).as("campo extra").isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.historico_da_conta_de_teste")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT conta_de_teste FROM equipe.ativacao WHERE cliente_id = " + B)).isEqualTo("f");
	}

	@Test
	void cax20_1_so_a_equipe_marca_e_cliente_sem_ativacao_ou_inexistente_e_404() {
		var painel = usuarioDoCliente(B, USUARIO_DE_B, "bia.b", Map.of("atendimento_indicadores", "ver"));
		var proibido = pedirFora("PUT", rota(B), painel, "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\"}");
		assertThat(status(proibido)).isEqualTo(403);
		assertThat(corpo(proibido).get("detail").asString()).isEqualTo("master");
		assertThat(status(pedirFora("PUT", rota(B), null, "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\"}"))).isEqualTo(401);
		assertThat(marcar(A, "{\"conta_de_teste\":true,\"motivo\":\"a instalação não tem ativação\"}")).as("o cliente da instalação").isEqualTo(404);
		assertThat(marcar(999, "{\"conta_de_teste\":true,\"motivo\":\"cliente que não existe\"}")).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.historico_da_conta_de_teste")).isEqualTo("0");
	}

	@Test
	void cax20_1_dois_pedidos_iguais_ao_mesmo_tempo_gravam_uma_linha_so_de_historico() throws Exception {
		var corpo = "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\"}";
		var largada = new java.util.concurrent.CountDownLatch(1);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			var token = tokenDoDonoDaEquipe();
			java.util.List<java.util.concurrent.Future<Integer>> respostas = new java.util.ArrayList<>();
			for (int i = 0; i < 2; i++) {
				respostas.add(pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar((java.util.concurrent.Callable<Integer>) () -> {
					largada.await();
					return status(pedirFora("PUT", rota(B), token, corpo));
				})));
			}
			largada.countDown();
			for (var r : respostas) {
				assertThat(r.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.historico_da_conta_de_teste WHERE cliente_id = " + B)).isEqualTo("1");
	}

	@Test
	void cax20_1_marca_e_desmarca_gravam_historico_so_quando_muda() {
		assertThat(marcar(B, "{\"conta_de_teste\":true,\"motivo\":\"conta de demonstração\"}")).isEqualTo(200);
		var repetida = pedirFora("PUT", rota(B), tokenDoDonoDaEquipe(), "{\"conta_de_teste\":true,\"motivo\":\"outra vez\"}");
		assertThat(status(repetida)).isEqualTo(200);
		assertThat(corpo(repetida).get("conta_de_teste").asBoolean()).isTrue();
		assertThat(corpo(repetida).get("marca").get("motivo").asString()).as("a marca vigente é a da primeira vez").isEqualTo("conta de demonstração");
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.historico_da_conta_de_teste")).isEqualTo("1");

		var tirada = pedirFora("PUT", rota(B), tokenDoDonoDaEquipe(), "{\"conta_de_teste\":false,\"motivo\":\"virou cliente de verdade\"}");
		assertThat(status(tirada)).isEqualTo(200);
		assertThat(corpo(tirada).get("conta_de_teste").asBoolean()).isFalse();
		assertThat(corpo(tirada).get("marca").get("marcada").asBoolean()).isFalse();
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.historico_da_conta_de_teste WHERE cliente_id = " + B)).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT membro_id FROM equipe.historico_da_conta_de_teste ORDER BY id LIMIT 1")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT conta_de_teste FROM equipe.ativacao WHERE cliente_id = " + B)).isEqualTo("f");
		assertThat(comoSuperusuario("SELECT conta_de_teste FROM equipe.ativacao WHERE cliente_id = " + C)).as("a outra conta não muda").isEqualTo("f");
	}

	@Test
	void cax20_2_a_lista_e_a_ficha_trazem_a_marca_e_a_ficha_diz_quem_quando_e_por_que() {
		assertThat(daLista(B).get("conta_de_teste").asBoolean()).isFalse();
		assertThat(ficha(B).get("cliente").get("conta_de_teste").asBoolean()).isFalse();
		assertThat(ficha(B).get("cliente").get("conta_de_teste_marca").isNull()).isTrue();

		marcarB();
		assertThat(daLista(B).get("conta_de_teste").asBoolean()).isTrue();
		assertThat(daLista(C).get("conta_de_teste").asBoolean()).isFalse();
		var marca = ficha(B).get("cliente").get("conta_de_teste_marca");
		assertThat(ficha(B).get("cliente").get("conta_de_teste").asBoolean()).isTrue();
		assertThat(marca.get("marcada").asBoolean()).isTrue();
		assertThat(marca.get("motivo").asString()).isEqualTo("conta de demonstração");
		assertThat(marca.get("em").asString()).isNotBlank();
		assertThat(marca.get("por").asString()).isNotBlank();
		assertThat(ficha(C).get("cliente").get("conta_de_teste").asBoolean()).isFalse();
	}

	@Test
	void cax20_4_a_conta_marcada_nao_tem_dia_do_teste_e_desmarcada_volta_a_contar_do_mesmo_inicio() {
		assertThat(daLista(B).get("dia_do_teste").asInt()).isEqualTo(3);
		marcarB();
		var marcada = daLista(B);
		assertThat(marcada.get("dia_do_teste").isNull()).isTrue();
		assertThat(marcada.get("inicio_do_teste").isNull()).isTrue();
		assertThat(ficha(B).get("resumo").get("dia_do_teste").isNull()).isTrue();
		assertThat(daLista(C).get("dia_do_teste").asInt()).as("a conta comum segue contando").isEqualTo(3);

		assertThat(marcar(B, "{\"conta_de_teste\":false,\"motivo\":\"virou cliente de verdade\"}")).isEqualTo(200);
		ForaDoContexto.chamar(fotografia::voltar);
		assertThat(daLista(B).get("dia_do_teste").asInt()).isEqualTo(3);
		assertThat(daLista(B).get("inicio_do_teste").asString()).isEqualTo("2026-10-12");
	}

	@Test
	void cax20_9_a_conversa_esperando_da_conta_marcada_continua_na_fila_e_no_contador() {
		assertThat(esperando().get("total").asLong()).isEqualTo(2);
		marcarB();
		var fila = esperando();
		assertThat(fila.get("total").asLong()).as("a fila é trabalho a fazer, não estatística").isEqualTo(2);
		assertThat(fila.get("clientes")).hasSize(2);
		assertThat(fila.get("conversas")).extracting(c -> c.get("cliente_id").asLong()).contains(B, C);
		assertThat(ficha(B).get("resumo").get("esperando_agora").asInt()).isEqualTo(1);
	}

	@Test
	void cax20_8_a_conta_marcada_sai_da_contagem_das_bases_em_bloco_unico() {
		var antes = corpo(obterFora("/api/equipe/suporte/bases-em-bloco-unico", tokenDoDonoDaEquipe()));
		assertThat(antes.get("total").asInt()).isEqualTo(2);
		marcarB();
		var depois = corpo(obterFora("/api/equipe/suporte/bases-em-bloco-unico", tokenDoDonoDaEquipe()));
		assertThat(depois.get("total").asInt()).isEqualTo(1);
		assertThat(depois.get("contas")).hasSize(1);
		assertThat(depois.get("contas").get(0).get("cliente_id").asLong()).isEqualTo(C);
		assertThat(ficha(B).get("bases_em_bloco_unico")).as("a ficha da própria conta segue avisando").hasSize(1);
	}

	@Test
	void cax20_8_a_conta_marcada_nao_conta_em_aprovados_na_semana() {
		var antes = corpo(obterFora("/api/equipe/cadastros/aprovados", tokenDoDonoDaEquipe()));
		assertThat(antes.get("aprovados_na_semana").asInt()).isEqualTo(2);
		marcarB();
		var depois = corpo(obterFora("/api/equipe/cadastros/aprovados", tokenDoDonoDaEquipe()));
		assertThat(depois.get("aprovados_na_semana").asInt()).isEqualTo(1);
		assertThat(depois.get("cadastros")).hasSize(1);
		assertThat(depois.get("cadastros").get(0).get("id").asLong()).isEqualTo(C);
	}

	@Test
	void cax20_9_a_marca_nao_desliga_nada_situacao_selos_e_numeros_continuam() {
		assertThat(daLista(B).get("atencao").toString()).contains("numero_desconectado");
		marcarB();
		var marcada = daLista(B);
		assertThat(marcada.get("situacao").asString()).isEqualTo("ativo");
		assertThat(marcada.get("atencao").toString()).as("o selo de número desconectado é função, não conta").contains("numero_desconectado");
		assertThat(marcada.get("numeros_total").asInt()).isEqualTo(1);
		assertThat(List.of(comoSuperusuario("SELECT situacao FROM cliente WHERE id = " + B))).containsExactly("ativo");
		assertThat(comoSuperusuario("SELECT count(*) FROM numero WHERE ativo")).isNotNull();
	}
}
