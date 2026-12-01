package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Os "Acessos da equipe" da ficha (spec U5 lote 3, U7; CAU5.7.5 a CAU5.7.8): aberturas seguidas da mesma pessoa, no mesmo modo e com o mesmo motivo viram uma linha
 * ("aberto_em" a "fim", "aberturas"), com a situação aberto, encerrado ou vencido; o que passa de 15 minutos de intervalo, outra pessoa, outro modo ou outro motivo é outra
 * linha, e o acesso de outro cliente nunca entra na conta. O relógio do teste é {@code AGORA} (15/10/2026, 14:30, hora local); os instantes semeados são locais também.
 */
class AcessosAgrupadosNaFichaTest extends BaseDoSuporte {

	private long ana;
	private long bia;

	@BeforeEach
	void membros() {
		ana = criarMembro("ana.da.equipe");
		bia = criarMembro("bia.da.equipe");
	}

	private static String acesso(long membro, long cliente, String modo, String motivo, String abertoEm, String expiraEm, String encerradoEm) {
		return "INSERT INTO equipe.acesso (membro_id, cliente_id, modo, motivo, aberto_em, expira_em, encerrado_em) VALUES (" + membro + ", " + cliente + ", '"
				+ modo
				+ "', " + (motivo == null ? "NULL" : "'" + motivo + "'") + ", '" + abertoEm + "', '" + expiraEm + "', "
				+ (encerradoEm == null ? "NULL" : "'" + encerradoEm + "'")
				+ ")";
	}

	private JsonNode acessosDe(long cliente) {
		var resposta = obterFora(LISTA + "/" + cliente, tokenDoDonoDaEquipe());
		assertThat(status(resposta)).isEqualTo(200);
		return corpo(resposta).get("acessos");
	}

	@Test
	void cau5_7_5_cinco_aberturas_seguidas_da_mesma_pessoa_viram_uma_linha_com_o_numero_de_aberturas() {
		naCamada(acesso(ana, A, "ver", null, "2026-10-15T13:00:00", "2026-10-15T14:00:00", "2026-10-15T13:01:00"),
				acesso(ana, A, "ver", null, "2026-10-15T13:02:00", "2026-10-15T14:02:00", "2026-10-15T13:03:00"),
				acesso(ana, A, "ver", null, "2026-10-15T13:05:00", "2026-10-15T14:05:00", "2026-10-15T13:06:00"),
				acesso(ana, A, "ver", null, "2026-10-15T13:10:00", "2026-10-15T14:10:00", "2026-10-15T13:11:00"),
				acesso(ana, A, "ver", null, "2026-10-15T13:20:00", "2026-10-15T14:20:00", "2026-10-15T13:42:00"));
		JsonNode acessos = acessosDe(A);
		assertThat(acessos.size()).isEqualTo(1);
		JsonNode linha = acessos.get(0);
		assertThat(linha.get("aberturas").asInt()).isEqualTo(5);
		assertThat(linha.get("situacao").asString()).isEqualTo("encerrado");
		assertThat(linha.get("membro").asString()).isEqualTo("ana.da.equipe");
		assertThat(linha.get("modo").asString()).isEqualTo("ver");
		assertThat(linha.get("aberto_em").asString()).contains("2026-10-15").contains("13:00");
		assertThat(linha.get("fim").asString()).contains("13:42");
	}

	@Test
	void cau5_7_6_intervalo_maior_que_15_minutos_outra_pessoa_outro_modo_e_outro_motivo_separam_as_linhas() {
		naCamada(acesso(ana, A, "ver", null, "2026-10-15T10:00:00", "2026-10-15T11:00:00", "2026-10-15T10:05:00"),
				acesso(ana, A, "ver", null, "2026-10-15T10:20:00", "2026-10-15T11:20:00", "2026-10-15T10:25:00"),
				acesso(bia, A, "ver", null, "2026-10-15T10:21:00", "2026-10-15T11:21:00", "2026-10-15T10:22:00"),
				acesso(ana, A, "editar", "ajuste do horario", "2026-10-15T10:22:00", "2026-10-15T11:22:00", "2026-10-15T10:30:00"),
				acesso(ana, A, "editar", "outro motivo", "2026-10-15T10:23:00", "2026-10-15T11:23:00", "2026-10-15T10:31:00"));
		JsonNode acessos = acessosDe(A);
		assertThat(acessos.size()).isEqualTo(5);
		for (JsonNode linha : acessos) {
			assertThat(linha.get("aberturas").asInt()).isEqualTo(1);
		}
	}

	@Test
	void cau5_7_7_a_situacao_diz_aberto_vencido_ou_encerrado_pelo_relogio_e_so_o_aberto_fica_sem_fim() {
		naCamada(acesso(ana, A, "ver", null, "2026-10-15T14:20:00", "2026-10-15T15:20:00", null),
				acesso(bia, A, "ver", null, "2026-10-15T12:00:00", "2026-10-15T13:00:00", null),
				acesso(ana, A, "editar", "ajuste", "2026-10-15T09:00:00", "2026-10-15T10:00:00", "2026-10-15T09:30:00"));
		JsonNode acessos = acessosDe(A);
		assertThat(acessos.size()).isEqualTo(3);
		JsonNode aberto = acessos.get(0);
		assertThat(aberto.get("situacao").asString()).isEqualTo("aberto");
		assertThat(aberto.get("fim").isNull()).isTrue();
		JsonNode vencido = acessos.get(1);
		assertThat(vencido.get("situacao").asString()).isEqualTo("vencido");
		assertThat(vencido.get("fim").asString()).contains("13:00");
		assertThat(vencido.get("encerrado_em").isNull()).isTrue();
		JsonNode encerrado = acessos.get(2);
		assertThat(encerrado.get("situacao").asString()).isEqualTo("encerrado");
		assertThat(encerrado.get("fim").asString()).contains("09:30");
		assertThat(encerrado.get("motivo").asString()).isEqualTo("ajuste");
	}

	@Test
	void cau5_7_8_grupo_com_um_acesso_ainda_valendo_e_aberto_e_o_acesso_de_outro_cliente_nao_entra() {
		naCamada(acesso(ana, A, "ver", null, "2026-10-15T14:00:00", "2026-10-15T15:00:00", "2026-10-15T14:05:00"),
				acesso(ana, A, "ver", null, "2026-10-15T14:10:00", "2026-10-15T15:10:00", null),
				acesso(ana, B, "ver", null, "2026-10-15T14:12:00", "2026-10-15T15:12:00", null));
		JsonNode acessos = acessosDe(A);
		assertThat(acessos.size()).isEqualTo(1);
		assertThat(acessos.get(0).get("aberturas").asInt()).isEqualTo(2);
		assertThat(acessos.get(0).get("situacao").asString()).isEqualTo("aberto");
		assertThat(acessosDe(B).get(0).get("aberturas").asInt()).isEqualTo(1);
	}
}
