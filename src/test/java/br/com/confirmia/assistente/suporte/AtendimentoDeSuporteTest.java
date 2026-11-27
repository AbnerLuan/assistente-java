package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * O registro de atendimento do suporte (spec Suporte, S2; CAS.9): o corpo é validado (minutos de 1 a 480, resumo de 1 a 500 caracteres, {@code em} nunca no futuro nem antes de 31 dias,
 * canal da lista, campo extra proibido), o registro válido dá 201 e a próxima fotografia põe a soma do mês em {@code minutos_de_suporte_mes}.
 */
class AtendimentoDeSuporteTest extends BaseDoSuporte {

	@Autowired
	private FotografiaDosClientes fotografia;

	private String token;

	@BeforeEach
	void membro() {
		token = tokenDoDonoDaEquipe();
	}

	private MvcResult registrar(long cliente, Map<String, Object> corpo) {
		return pedirFora("POST", LISTA + "/" + cliente + "/atendimentos", token, JSON.writeValueAsString(corpo));
	}

	private static Map<String, Object> valido() {
		var m = new LinkedHashMap<String, Object>();
		m.put("canal", "whatsapp");
		m.put("minutos", 20);
		m.put("resumo", "Ajuda para reconectar o número da recepção");
		return m;
	}

	private static Map<String, Object> com(String campo, Object valor) {
		var m = valido();
		m.put(campo, valor);
		return m;
	}

	@Test
	void cas9_valor_invalido_da_422_com_detail_e_nada_e_gravado() {
		var invalidos = List.of(com("minutos", 0), com("minutos", 481), com("resumo", "x".repeat(501)), com("resumo", "   "), com("canal", "email"),
				com("minutos", "20"), com("em", "2026-10-15T14:31:00"), com("em", "2026-09-13T14:00:00"), com("em", "ontem"), com("extra", 1));
		for (Map<String, Object> corpo : invalidos) {
			MvcResult resposta = registrar(A, corpo);
			assertThat(status(resposta)).as(corpo.toString().replace(valido().get("resumo").toString(), "...")).isEqualTo(422);
			assertThat(corpo(resposta).get("detail").isArray()).isTrue();
		}
		assertThat(status(registrar(A, new LinkedHashMap<>()))).as("sem campos obrigatórios").isEqualTo(422);
		assertThat(status(pedirFora("POST", LISTA + "/" + A + "/atendimentos", token, "[]"))).isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.atendimento_de_suporte")).isEqualTo("0");
	}

	@Test
	void cas9_os_limites_exatos_passam() {
		assertThat(status(registrar(A, com("minutos", 1)))).isEqualTo(201);
		assertThat(status(registrar(A, com("minutos", 480)))).isEqualTo(201);
		assertThat(status(registrar(A, com("resumo", "x".repeat(500))))).isEqualTo(201);
		// 31 dias para trás ainda vale; agora mesmo também
		assertThat(status(registrar(A, com("em", "2026-09-14T14:30:00")))).isEqualTo(201);
		assertThat(status(registrar(A, com("em", "2026-10-15T14:30:00")))).isEqualTo(201);
		assertThat(status(registrar(A, com("canal", "reuniao")))).isEqualTo(201);
	}

	@Test
	void cas9_o_registro_valido_da_201_grava_quem_atendeu_e_a_proxima_fotografia_soma_o_mes() {
		MvcResult criado = registrar(A, valido());
		assertThat(status(criado)).isEqualTo(201);
		JsonNode corpo = corpo(criado);
		assertThat(corpo.get("id").asLong()).isPositive();
		assertThat(corpo.get("canal").asString()).isEqualTo("whatsapp");
		assertThat(corpo.get("minutos").asInt()).isEqualTo(20);
		assertThat(corpo.get("em").asString()).as("sem em, agora").isEqualTo("2026-10-15T14:30:00");
		assertThat(corpo.has("resumo")).as("a resposta não repete o resumo").isFalse();
		assertThat(comoSuperusuario("SELECT membro_id FROM equipe.atendimento_de_suporte")).isEqualTo(String.valueOf(DONO_ID));
		assertThat(status(registrar(A, com("minutos", 15)))).isEqualTo(201);
		// um de setembro (dentro dos 31 dias) não entra na soma de outubro
		assertThat(status(registrar(A, com("em", "2026-09-20T10:00:00")))).isEqualTo(201);
		// um de B não entra na soma de A
		assertThat(status(registrar(B, com("minutos", 100)))).isEqualTo(201);
		ForaDoContexto.chamar(fotografia::voltar);
		assertThat(resumo(A, "minutos_de_suporte_mes")).isEqualTo("35");
		assertThat(resumo(B, "minutos_de_suporte_mes")).isEqualTo("100");
		JsonNode ficha = corpo(obterFora(LISTA + "/" + A, token));
		assertThat(ficha.get("suporte").get("minutos_mes").asInt()).isEqualTo(35);
		assertThat(ficha.get("resumo").get("minutos_de_suporte_mes").asInt()).isEqualTo(35);
		assertThat(ficha.get("suporte").get("ultimos").size()).isEqualTo(3);
		JsonNode lista = corpo(obterFora(LISTA, token));
		assertThat(lista.get(0).has("minutos_de_suporte_mes")).isTrue();
	}

	@Test
	void cas9_o_mes_vira_no_fuso_da_instalacao() {
		// 00:30 de 1º de novembro na instalação ainda é 31 de outubro em UTC: o minuto é de novembro
		relogio.definir(LocalDateTime.of(2026, 11, 1, 0, 30, 0));
		token = tokenDoDonoDaEquipe();
		assertThat(status(registrar(A, com("em", "2026-10-31T23:50:00")))).isEqualTo(201);
		assertThat(status(registrar(A, com("em", "2026-11-01T00:10:00")))).isEqualTo(201);
		ForaDoContexto.chamar(fotografia::voltar);
		assertThat(resumo(A, "minutos_de_suporte_mes")).isEqualTo("20");
	}

	@Test
	void cas9_cliente_que_nao_existe_da_404() {
		assertThat(status(registrar(9999, valido()))).isEqualTo(404);
		assertThat(status(pedirFora("POST", LISTA + "/abc/atendimentos", token, JSON.writeValueAsString(valido())))).isEqualTo(422);
	}

	@Test
	void cas9_a_lista_mostra_os_minutos_do_mes_do_cliente() {
		registrar(A, valido());
		ForaDoContexto.chamar(fotografia::voltar);
		JsonNode lista = corpo(obterFora(LISTA, token));
		for (JsonNode item : lista) {
			assertThat(item.get("minutos_de_suporte_mes").asInt()).isEqualTo(item.get("id").asLong() == A ? 20 : 0);
		}
	}
}
