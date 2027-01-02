package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;

import static org.mockito.Mockito.doReturn;

/** CAGD.1, CAGD.2 e CAGD.4 (privado): quem pode comandar consulta e altera a agenda pelo privado, sem virar conversa de cliente. */
class AgenteNoPrivadoTest extends BaseDoAgente {

	@MockitoSpyBean
	private ContatosIgnorados ignorados;

	private void consultaResponde() {
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-22")), ferramenta("responder", resp("ok", false)));
	}

	private void nadaDeCliente() {
		assertThat(contar("conversa", "jid = ?", DONA)).isZero();
		assertThat(contar("mensagem", "jid = ?", DONA)).isZero();
		assertThat(contarDaAgenda("atendimento_pedido")).isZero();
	}

	private void seguiuOFluxoDeSempre() {
		assertThat(comandos()).as("nenhum comando").isZero();
		assertThat(chamadas()).as("nenhum modelo da agenda").noneMatch(p -> p.json().toString().contains("agenda_do_dia"));
		assertThat(aDona()).noneMatch(t -> t.startsWith("📋"));
	}

	@Test
	void cagd1_consulta_pelo_privado_sem_abrir_conversa() {
		consultaResponde();
		donaDiz("como está quinta?");
		assertThat(ultimaADona()).startsWith("📋 Quinta 22/10");
		assertThat(chamadas().getFirst().json().path("messages").get(0).path("content").asString()).contains("<canal>conversa privada</canal>")
				.contains("<comando>como está quinta?</comando>");
		assertThat(jdbc.sql("SELECT grupo_jid FROM agenda_comando").query(String.class).single()).isEqualTo(DONA);
		nadaDeCliente();
	}

	@Test
	void cagd1_o_telefone_casa_sem_o_nono_digito() {
		consultaResponde();
		postar("atend-a", msg("554277770001" + SUFIXO).texto("como está quinta?"));
		assentar();
		assertThat(aoTelefone("554277770001")).hasSize(1);
		assertThat(comandos()).isEqualTo(1);
		assertThat(contar("conversa", "jid LIKE ?", "554277770001%")).isZero();
	}

	@Test
	void cagd2_um_fixo_com_os_mesmos_oito_digitos_nao_comanda() {
		semearAg("UPDATE agenda_aviso_telefone SET telefone = '554232220001'");
		consultaResponde();
		// um celular com o nono dígito cujos oito dígitos coincidem com os do fixo cadastrado
		postar("atend-a", msg("5542" + "9" + "32220001" + SUFIXO).texto("como está quinta?"));
		assentar();
		assertThat(comandos()).isZero();
		assertThat(EntradaDoGrupo.semNonoDigitoDeCelular("5542932220001")).isEqualTo("5542932220001");
		assertThat(EntradaDoGrupo.semNonoDigitoDeCelular("554232220001")).isEqualTo("554232220001");
		assertThat(EntradaDoGrupo.semNonoDigitoDeCelular("5542977770001")).isEqualTo("554277770001");
	}

	@Test
	void o_custo_do_privado_nao_guarda_o_telefone() {
		consultaResponde();
		donaDiz("como está quinta?");
		assertThat(jdbc.sql("SELECT DISTINCT jid FROM uso WHERE tipo = 'agenda_comando'").query(String.class).list())
				.containsExactly(AgendaPeloGrupo.JID_DO_PRIVADO);
	}

	@Test
	void a_exclusao_por_titular_tira_o_telefone_dos_registros_mesmo_sem_conversa_e_sem_rodar_de_novo() {
		consultaResponde();
		var m = msg(DONA, "AGD-TITULAR").texto("como está quinta?");
		postar("atend-a", m);
		assentar();
		// pedida sem o nono dígito
		retencao.apagarTitular(numA, "554277770001" + SUFIXO);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_comando c WHERE c::text LIKE '%77770001%'").query(Long.class).single()).isZero();
		assertThat(comandos()).isEqualTo(1);
		postar("atend-a", m);
		assentar();
		assertThat(comandos()).isEqualTo(1);
		assertThat(aDona()).hasSize(1);
	}

	@Test
	void cagd1_a_mesma_mensagem_reprocessada_nao_repete() {
		consultaResponde();
		var m = msg(DONA, "AGD-REPETIDA").texto("como está quinta?");
		postar("atend-a", m);
		assentar();
		postar("atend-a", m);
		assentar();
		assertThat(aDona()).hasSize(1);
	}

	@Test
	void cagd2_telefone_sem_permissao_de_comandar_nao_executa() {
		semearAg("UPDATE agenda_aviso_telefone SET opera = false");
		consultaResponde();
		donaDiz("como está quinta?");
		seguiuOFluxoDeSempre();
	}

	@Test
	void cagd2_telefone_removido_nao_executa() {
		semearAg("DELETE FROM agenda_aviso_telefone");
		consultaResponde();
		donaDiz("como está quinta?");
		seguiuOFluxoDeSempre();
	}

	@Test
	void cagd2_numero_em_teste_so_atende_os_telefones_liberados() {
		doReturn(true).when(ignorados).restrito(numA, DONA);
		consultaResponde();
		donaDiz("como está quinta?");
		seguiuOFluxoDeSempre();
	}

	@Test
	void cagd2_mensagem_do_proprio_numero_nao_executa() {
		consultaResponde();
		postar("atend-a", msg(DONA).deMim().texto("como está quinta?"));
		assentar();
		seguiuOFluxoDeSempre();
	}

	@Test
	void cagd2_agenda_desligada_segue_o_fluxo_de_hoje() {
		ligarAFuncao(false);
		consultaResponde();
		donaDiz("como está quinta?");
		seguiuOFluxoDeSempre();
		assertThat(contar("conversa", "jid = ?", DONA)).isEqualTo(1);
	}

	@Test
	void imagem_e_encaminhada_ganham_uma_resposta_curta_por_hora() {
		postar("atend-a", msg(DONA).imagem("legenda", "image/jpeg"));
		assentar();
		postar("atend-a", msg(DONA).comContexto("cancela tudo", Map.of("isForwarded", true)));
		assentar();
		assertThat(aDona()).containsExactly(EntradaDoGrupo.SO_TEXTO_OU_AUDIO);
		assertThat(comandos()).isZero();
		assertThat(chamadas()).isEmpty();
		vencer(3601);
		postar("atend-a", msg(DONA).imagem("legenda", "image/jpeg"));
		assentar();
		assertThat(aDona()).hasSize(2);
		nadaDeCliente();
	}

	@Test
	void reacao_fica_em_silencio() {
		postar("atend-a", msg(DONA).cru(Map.of("reactionMessage", Map.of("text", "👍")), "reactionMessage"));
		assentar();
		assertThat(aDona()).isEmpty();
		nadaDeCliente();
	}

	@Test
	void cagd4_audio_no_privado_executa_como_texto_e_o_transcrito_nao_e_gravado() {
		consultaResponde();
		audioDiz(DONA, null, "como está quinta SENTINELA-DO-AUDIO?");
		assertThat(ultimaADona()).startsWith("📋");
		assertThat(chamadas().getFirst().json().toString()).contains("SENTINELA-DO-AUDIO");
		assertThat(comoSuperusuarioContem("SENTINELA-DO-AUDIO")).isFalse();
		assertThat(log.tudo()).doesNotContain("SENTINELA-DO-AUDIO");
		assertThat(evo.pedidos()).noneMatch(p -> p.corpo() != null && p.corpo().contains("SENTINELA-DO-AUDIO"));
		nadaDeCliente();
	}

	@Test
	void cagd4_audio_longo_ou_com_falha_pede_para_escrever() {
		evo.midia("bytes".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		postar("atend-a", msg(DONA).audio(121));
		assentar();
		assertThat(evo.chamadas("midia")).as("longo nem é baixado").isEmpty();
		PonteDasFalsas.transcritorResponder(500, "quebrou");
		postar("atend-a", msg(DONA).audio(10));
		assentar();
		assertThat(aDona()).containsExactly(AgendaPeloGrupo.AUDIO_NAO_ENTENDIDO, AgendaPeloGrupo.AUDIO_NAO_ENTENDIDO);
		assertThat(chamadas()).isEmpty();
	}

	/** O texto aparece em alguma coluna de texto das tabelas em que a mensagem poderia ter caído? */
	private boolean comoSuperusuarioContem(String trecho) {
		String sql = "SELECT EXISTS (SELECT 1 FROM mensagem m WHERE m::text LIKE ?) OR EXISTS (SELECT 1 FROM agenda_comando c WHERE c::text LIKE ?) "
				+ "OR EXISTS (SELECT 1 FROM mensagem_enviada e WHERE e::text LIKE ?) OR EXISTS (SELECT 1 FROM agenda_recado r WHERE r::text LIKE ?)";
		String padrao = "%" + trecho + "%";
		return jdbc.sql(sql).params(padrao, padrao, padrao, padrao).query(Boolean.class).single();
	}
}
