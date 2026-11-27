package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * A aplicação pela equipe (Conta D11, D10): o membro abre o "ver como" do cliente B em modo editar e aplica o modelo ao número de B; o dado de A não muda e a
 * linha de auditoria vai para B. No modo "ver", a escrita é recusada e nada muda.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class ModeloVerComoDaEquipeTest extends BaseDoNicho {

	private static final long NUMERO_DE_B = 201;

	@BeforeEach
	void semearB() {
		numeroComoNovo(numA);
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, telefone, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', '5500000000031', now())",
				"INSERT INTO atendimento_config (numero_id, modo, fuso, atualizado_em) VALUES (" + NUMERO_DE_B + ", 'desligado', 'America/Sao_Paulo', now())");
	}

	private MvcResult fora(String metodo, String url, String token, String corpo) {
		return ForaDoContexto.chamar(() -> {
			var b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), url).header("Authorization", "Bearer " + token);
			if (corpo != null) {
				b.contentType("application/json").content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			}
			return mvc.perform(b).andReturn();
		});
	}

	private String acesso(String modo) {
		String membro = assinar(CABECALHO,
				"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1))
						+ "}",
				SEGREDO);
		var r = fora("POST", "/api/equipe/clientes/2/acesso", membro, "{\"modo\":\"" + modo + "\",\"motivo\":\"configurar o modelo\"}");
		assertThat(status(r)).isEqualTo(201);
		return corpo(r).get("token").asString();
	}

	private String doBanco(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void a_equipe_com_acesso_de_edicao_aplica_o_modelo_so_ao_cliente_acessado() {
		String token = acesso("editar");
		assertThat(status(fora("GET", "/api/atendimento/nichos", token, null))).isEqualTo(200);
		var r = fora("POST", "/api/atendimento/numeros/" + NUMERO_DE_B + "/modelo", token, "{\"nicho\":\"estetica\",\"sobrescrever\":false}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(doBanco("SELECT nicho FROM atendimento_config WHERE numero_id = " + NUMERO_DE_B + " AND tenant_id = 2")).isEqualTo("estetica");
		assertThat(doBanco("SELECT count(*) FROM retomada_config WHERE numero_id = " + NUMERO_DE_B + " AND tenant_id = 2")).isEqualTo("1");
		assertThat(doBanco("SELECT count(*) FROM atendimento_config WHERE nicho IS NOT NULL AND tenant_id = 1")).as("o cliente A não mudou").isEqualTo("0");
		assertThat(doBanco(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND rota = '/api/atendimento/numeros/{numero_id}/modelo' AND login LIKE 'equipe:%'"))
				.isEqualTo("1");
		// o número de A não é alcançável com o acesso a B
		assertThat(status(fora("POST", "/api/atendimento/numeros/" + numA + "/modelo", token, "{\"nicho\":\"estetica\"}"))).isEqualTo(404);
		assertThat(linhaDaConfig(numA).get("nicho")).isNull();
	}

	@Test
	void o_acesso_so_de_leitura_nao_aplica_o_modelo() {
		String token = acesso("ver");
		assertThat(status(fora("GET", "/api/atendimento/nichos", token, null))).isEqualTo(200);
		var r = fora("POST", "/api/atendimento/numeros/" + NUMERO_DE_B + "/modelo", token, "{\"nicho\":\"estetica\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(doBanco("SELECT nicho FROM atendimento_config WHERE numero_id = " + NUMERO_DE_B + " AND tenant_id = 2")).isNull();
	}
}
