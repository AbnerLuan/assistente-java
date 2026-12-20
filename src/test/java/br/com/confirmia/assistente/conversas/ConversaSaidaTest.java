package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * CA27.2 e CA27.3: a saída da conversa tem um campo por coluna de {@code conversa} (menos {@code resumo}), mais os dois
 * calculados; {@code limite_diario_usd} sai como número ou {@code null}; e o repositório está fatiado em três classes.
 */
class ConversaSaidaTest extends BaseDeConversas {

	private static final Set<String> CALCULADOS_DA_LISTA = Set.of("numero_apelido", "destino_nome");
	/** {@code ultima_entrada_em} (V58, spec Meta D6) é interna: a janela de 24 h do canal Meta; não muda o contrato da API. */
	private static final Set<String> NAO_SAEM = Set.of("resumo", "ultima_entrada_em");

	/** As colunas do contrato: a do cliente (V4) nunca sai pela API (spec F2, D15). */
	private Set<String> colunasDeConversa() {
		var colunas = new TreeSet<String>();
		for (var linha : jdbc.sql(
				"SELECT column_name AS name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'conversa' "
						+ "AND column_name <> 'tenant_id' ORDER BY ordinal_position")
				.query().listOfRows()) {
			colunas.add((String) linha.get("name"));
		}
		return colunas;
	}

	@Test
	void ca27_2_cada_coluna_de_conversa_menos_resumo_e_um_campo_de_conversa_saida_e_vice_versa() {
		var campos = new TreeSet<String>();
		for (var c : ConversaSaida.class.getRecordComponents()) {
			var anotacao = c.getAccessor().getAnnotation(JsonProperty.class);
			campos.add(anotacao != null ? anotacao.value() : c.getName());
		}
		var esperados = new TreeSet<>(colunasDeConversa());
		esperados.removeAll(NAO_SAEM);
		esperados.addAll(CALCULADOS_DA_LISTA);
		assertThat(campos).as("coluna nova sem campo, ou campo que não é coluna").isEqualTo(esperados);
		assertThat(campos).doesNotContain("resumo");
	}

	@Test
	void ca27_2_o_json_do_detalhe_tem_as_colunas_menos_resumo_mais_os_calculados() {
		long c = novaConversa(JID_A);
		sql("UPDATE conversa SET resumo = 'texto do resumo' WHERE id = ?", c);
		var d = ok(leitura(url(c)));
		var esperados = new ArrayList<>(colunasDeConversa());
		esperados.removeAll(NAO_SAEM);
		esperados.addAll(CALCULADOS_DA_LISTA);
		esperados.addAll(List.of("custo_hoje", "custo_mes"));
		assertThat(chaves(d)).containsExactlyInAnyOrderElementsOf(esperados);
		var lista = ok(leitura("/api/conversas")).get(0);
		var daLista = new ArrayList<>(esperados);
		daLista.removeAll(List.of("custo_hoje", "custo_mes"));
		assertThat(chaves(lista)).containsExactlyInAnyOrderElementsOf(daLista);
	}

	@Test
	void ca27_2_limite_diario_usd_sai_como_numero_com_e_sem_casas_e_null_quando_nulo() {
		long a = novaConversa(JID_A);
		long b = novaConversa(JID_B);
		long c = novaConversa(JID_C);
		sql("UPDATE conversa SET limite_diario_usd = 1 WHERE id = ?", a);
		sql("UPDATE conversa SET limite_diario_usd = 1.5 WHERE id = ?", b);
		sql("UPDATE conversa SET limite_diario_usd = NULL WHERE id = ?", c);
		var ra = leitura(url(a));
		assertThat(ok(ra).get("limite_diario_usd").isNumber()).isTrue();
		assertThat(compacto(ra)).contains("\"limite_diario_usd\":1.0,");
		var rb = leitura(url(b));
		assertThat(ok(rb).get("limite_diario_usd").asDouble()).isEqualTo(1.5);
		assertThat(compacto(rb)).contains("\"limite_diario_usd\":1.5,");
		var rc = leitura(url(c));
		assertThat(ok(rc).get("limite_diario_usd").isNull()).isTrue();
		assertThat(compacto(rc)).contains("\"limite_diario_usd\":null,");
		for (var item : ok(leitura("/api/conversas"))) {
			long id = item.get("id").asLong();
			if (id == c) {
				assertThat(item.get("limite_diario_usd").isNull()).isTrue();
			}
			else {
				assertThat(item.get("limite_diario_usd").isNumber()).isTrue();
			}
		}
	}

	private static Set<String> metodos(Class<?> tipo) {
		var nomes = new TreeSet<String>();
		for (Method m : tipo.getDeclaredMethods()) {
			if (!m.isSynthetic()) {
				nomes.add(m.getName());
			}
		}
		return nomes;
	}

	@Test
	void ca27_3_o_repositorio_de_conversas_nao_tem_mais_janela_busca_gravacao_nem_lembretes() {
		var restantes = metodos(RepositorioDeConversas.class);
		assertThat(restantes).doesNotContain("janela", "tamanhoDaJanela", "mensagemContinua", "buscarMensagens", "gravarMensagem",
				"separarParaExtracao", "avancarJanela", "criarLembrete", "lembretesPendentes", "cancelarLembrete");
		assertThat(restantes).noneMatch(n -> n.toLowerCase().contains("lembrete") || n.toLowerCase().contains("janela"));
		assertThat(restantes).contains("obter", "cadastrar", "fatos", "gravarResumo", "mensagens", "emTransacao");
	}

	@Test
	void ca27_3_os_novos_repositorios_tem_os_metodos_que_sairam() {
		assertThat(metodos(RepositorioDoHistorico.class)).contains("gravarMensagem", "janela", "tamanhoDaJanela",
				"mensagemContinua", "buscarMensagens", "separarParaExtracao", "avancarJanela");
		assertThat(metodos(RepositorioDeLembretes.class)).contains("criarLembrete", "lembretesPendentes", "cancelarLembrete");
		assertThat(metodos(RepositorioDoHistorico.class)).doesNotContain("criarLembrete");
		assertThat(metodos(RepositorioDeLembretes.class)).doesNotContain("janela", "gravarMensagem");
	}
}
