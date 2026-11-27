package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.HashDaSupressao;

/** HMAC com segredo no valor da lista de supressão da retomada (LGPD, VR): determinismo, por cliente, exclusão por titular, formato antigo, subida e log. */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@ExtendWith(OutputCaptureExtension.class)
@Timeout(300)
class SupressaoPorHmacTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);
	private static final String SEGREDO = "segredo-sintetico-unitario-0123456789-abcdefghij";

	@org.springframework.beans.factory.annotation.Autowired
	RepositorioDaRetomada repositorio;

	@Value("${assistente.retomada.supressao.segredo}")
	String segredoDosTestes;

	@Test
	void o_hmac_e_deterministico_por_cliente_e_diferente_entre_clientes() {
		var hash = HashDaSupressao.com(true, SEGREDO);
		assertThat(hash.valor(1, CLI)).isEqualTo(hash.valor(1, CLI)).startsWith("hmac1:").hasSize("hmac1:".length() + 64);
		assertThat(hash.valor(1, CLI)).as("mesmo jid em outro cliente").isNotEqualTo(hash.valor(2, CLI));
		assertThat(hash.valor(1, CLI)).as("outro jid").isNotEqualTo(hash.valor(1, CLI + "x"));
		assertThat(HashDaSupressao.com(true, SEGREDO + "outro").valor(1, CLI)).as("outro segredo").isNotEqualTo(hash.valor(1, CLI));
		assertThat(hash.valor(1, CLI)).as("não é o SHA-256 puro").isNotEqualTo(HashDaSupressao.valorAntigo(CLI));
	}

	@Test
	void sem_segredo_ou_com_segredo_curto_e_a_retomada_ligada_a_subida_falha_sem_citar_o_valor() {
		assertThatThrownBy(() -> HashDaSupressao.com(true, "")).isInstanceOf(IllegalStateException.class).hasMessageContaining("RETOMADA_SUPRESSAO_SEGREDO");
		String curto = "curto-demais-123";
		assertThatThrownBy(() -> HashDaSupressao.com(true, curto)).isInstanceOf(IllegalStateException.class).hasMessageContaining("RETOMADA_SUPRESSAO_SEGREDO")
				.message().doesNotContain(curto);
		assertThat(HashDaSupressao.com(false, "")).as("retomada desligada sobe sem o segredo").isNotNull();
		assertThat(HashDaSupressao.com(true, SEGREDO)).isNotNull();
	}

	@Test
	void a_exclusao_por_titular_grava_hmac1_e_a_retomada_nao_envia_depois(CapturedOutput saida) {
		retomavel(CLI);
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', ?)").params(numA, CLI, F.format(SEGUNDA_1830))
				.update();
		retencao.apagarTitular(numA, CLI);
		var marca = jdbc.sql("SELECT tenant_id, jid FROM contato_sem_retomada").query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).single();
		assertThat(marca[1]).isEqualTo(HashDaSupressao.com(true, segredoDosTestes).valor(Long.parseLong(marca[0]), CLI)).startsWith("hmac1:");
		assertThat(marca[1]).doesNotContain(CLI_TEL);
		// o contato volta a ter conversa elegível: a marca com HMAC segura a retomada
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
		assertThat(saida.getAll()).as("o segredo nunca vai ao log").doesNotContain(segredoDosTestes);
	}

	@Test
	void o_formato_antigo_sha256_continua_suprimindo() {
		retomavel(CLI);
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', ?)")
				.params(numA, HashDaSupressao.valorAntigo(CLI), F.format(SEGUNDA_1830)).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
	}

	@Test
	void marca_de_outro_contato_nao_suprime() {
		retomavel(CLI);
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', ?)")
				.params(numA, HashDaSupressao.valorAntigo(CLI + "9"), F.format(SEGUNDA_1830)).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("a marca é de outro jid").isEqualTo(1);
	}

	@Test
	void quero_receber_tira_a_marca_hmac1_e_o_contato_volta_a_ser_retomado() {
		retomavel(CLI);
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', ?)").params(numA, CLI, F.format(SEGUNDA_1830))
				.update();
		retencao.apagarTitular(numA, CLI);
		assertThat(jdbc.sql("SELECT jid FROM contato_sem_retomada").query(String.class).single()).startsWith("hmac1:");
		retomavel(CLI);
		assertThat(repositorio.tirarMarca(numA, CLI)).isTrue();
		assertThat(contar("contato_sem_retomada", "")).isZero();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
	}
}
