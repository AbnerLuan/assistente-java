package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Os ganchos da VR no que já existia: o expurgo diário apaga as reservas da retomada com mais de 90 dias (e só elas), a marca "sem retomada" nunca expira
 * nem sai na exclusão por titular, e a subida do agendador resolve as reservas {@code enviando} da queda como {@code incerta}.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(240)
class RetencaoEAgendadorDaRetomadaTest extends BaseDoAtendimento {

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 20, 4, 0, 0);

	@org.springframework.beans.factory.annotation.Autowired
	Agendador agendador;

	private static final java.time.format.DateTimeFormatter F = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private void reserva(long conversa, int tentativa, String estado, LocalDateTime reservadaEm, int inicioDias) {
		jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, ?, ?, ?)")
				.params(conversa, F.format(AGORA.minusDays(inicioDias)), tentativa, estado, F.format(reservadaEm)).update();
	}

	@Test
	void vr_expurgo_apaga_as_reservas_com_mais_de_90_dias_o_prazo_exato_fica_e_o_mapa_de_contagens_nao_ganha_chave() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		reserva(c, 1, "enviada", AGORA.minusDays(90).minusSeconds(1).withNano(0), 200);
		reserva(c, 2, "falhou", AGORA.minusDays(400), 200);
		reserva(c, 3, "incerta", AGORA.minusDays(90), 200);
		reserva(c, 1, "enviada", AGORA.minusDays(89), 100);
		reserva(c, 1, "enviando", AGORA.minusDays(1), 50);
		Map<String, Long> contagens = retencao.expurgar(AGORA);
		assertThat(contar("retomada_envio", "")).as("saem as de 90 dias e 1 s e de 400 dias").isEqualTo(3);
		assertThat(contagens.keySet()).as("o conjunto de chaves é contrato do RetencaoTest").noneMatch(k -> k.contains("retomada"));
	}

	@Test
	void vr_a_marca_sem_retomada_sobrevive_ao_expurgo_e_a_exclusao_por_titular_e_as_reservas_saem_com_a_conversa() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		reserva(c, 1, "enviada", AGORA.minusDays(2), 5);
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', '2024-01-01T00:00:00')").params(numA, CLI)
				.update();
		retencao.expurgar(AGORA);
		assertThat(contar("contato_sem_retomada", "")).as("nunca expira").isEqualTo(1);
		retencao.apagarTitular(numA, CLI);
		assertThat(contar("retomada_envio", "")).as("a reserva vai com a conversa (cascade)").isZero();
		assertThat(contar("contato_sem_retomada", "")).as("lista de supressão: apagá-la voltaria a mandar mensagem a quem pediu para parar").isEqualTo(1);
		// LGPD: o telefone não fica em claro; a marca guarda só o SHA-256 do jid
		assertThat(contar("contato_sem_retomada", "jid = ?", CLI)).as("o jid em claro saiu").isZero();
		String hash = jdbc.sql("SELECT jid FROM contato_sem_retomada").query(String.class).single();
		assertThat(hash).isEqualTo(Retencao.HASH_DO_JID + sha256(CLI));
		assertThat(hash).doesNotContain(CLI_TEL);
	}

	@Test
	void vr_duas_exclusoes_por_titular_do_mesmo_contato_nao_colidem_no_hash() {
		relogio.definir(AGORA);
		semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', '2024-01-01T00:00:00')").params(numA, CLI)
				.update();
		retencao.apagarTitular(numA, CLI);
		// volta, pede para parar de novo e é excluída outra vez
		semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, 'palavra', '2024-02-01T00:00:00')").params(numA, CLI)
				.update();
		retencao.apagarTitular(numA, CLI);
		assertThat(contar("contato_sem_retomada", "")).as("uma marca só, a do hash").isEqualTo(1);
		assertThat(contar("contato_sem_retomada", "jid = ?", CLI)).isZero();
		assertThat(jdbc.sql("SELECT jid FROM contato_sem_retomada").query(String.class).single()).startsWith(Retencao.HASH_DO_JID);
	}

	@Test
	void vr_a_subida_do_agendador_resolve_as_reservas_enviando_como_incertas() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		reserva(c, 1, "enviando", relogio.instant().atZone(br.com.confirmia.assistente.base.teste.RelogioDeTeste.ZONA).toLocalDateTime().minusMinutes(1), 3);
		reserva(c, 2, "enviada", relogio.instant().atZone(br.com.confirmia.assistente.base.teste.RelogioDeTeste.ZONA).toLocalDateTime().minusMinutes(1), 3);
		ForaDoContexto.executar(() -> agendador.recuperarNaSubida());
		assertThat(contar("retomada_envio", "estado = 'incerta'")).isEqualTo(1);
		assertThat(contar("retomada_envio", "estado = 'enviando'")).isZero();
		assertThat(contar("retomada_envio", "estado = 'enviada'")).isEqualTo(1);
	}

	private static String sha256(String texto) {
		try {
			return java.util.HexFormat.of()
					.formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(texto.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		}
		catch (java.security.NoSuchAlgorithmException ausente) {
			throw new IllegalStateException(ausente);
		}
	}
}
