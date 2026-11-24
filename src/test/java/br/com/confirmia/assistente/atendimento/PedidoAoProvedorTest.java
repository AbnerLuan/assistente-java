package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** CA28.5: o mapa do pedido tipado tem as chaves, a ordem, os tipos e as ausências do contrato. */
class PedidoAoProvedorTest {

	private static PedidoAoProvedor pedido(PedidoAoProvedor.Atendente a, PedidoAoProvedor.Cliente c, PedidoAoProvedor.Contexto x,
			List<PedidoAoProvedor.Mensagem> mensagens) {
		return new PedidoAoProvedor(1, "p-1", "real", "2026-10-16T14:30:00-03:00", "c-7", a, c, x, mensagens, "m-3");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> mapa(Object valor) {
		return (Map<String, Object>) valor;
	}

	@Test
	void ca28_5_chaves_de_topo_na_ordem_do_contrato() {
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", "Bot", "5542999990021"),
				new PedidoAoProvedor.Cliente("5542999540171", "Zé"), new PedidoAoProvedor.Contexto(true, "America/Sao_Paulo"),
				List.of(new PedidoAoProvedor.Mensagem("m-3", "cliente", "texto", "oi", "2026-10-16T14:00:00-03:00"))).paraMapa();
		assertThat(List.copyOf(m.keySet())).containsExactly("versao", "pedido_id", "modo", "enviado_em", "conversa", "atendente", "cliente",
				"contexto", "mensagens", "novas_a_partir_de");
		assertThat(m.get("versao")).isInstanceOf(Integer.class).isEqualTo(1);
		assertThat(mapa(m.get("conversa"))).containsExactly(Map.entry("id", "c-7"), Map.entry("canal", "whatsapp"));
		assertThat(List.copyOf(mapa(m.get("atendente")).keySet())).containsExactly("numero_id", "nome", "telefone");
		assertThat(List.copyOf(mapa(m.get("cliente")).keySet())).containsExactly("telefone", "nome_whatsapp");
		assertThat(mapa(m.get("contexto"))).containsExactly(Map.entry("dentro_do_horario", true),
				Map.entry("fuso", "America/Sao_Paulo"));
		assertThat(mapa(m.get("contexto")).get("dentro_do_horario")).isInstanceOf(Boolean.class);
		var item = mapa(((List<?>) m.get("mensagens")).getFirst());
		assertThat(List.copyOf(item.keySet())).containsExactly("id", "autor", "tipo", "texto", "enviada_em");
		assertThat(m.get("novas_a_partir_de")).isEqualTo("m-3");
	}

	@Test
	void ca28_5_nome_telefone_e_nome_whatsapp_ausentes_nao_viram_chave() {
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", null, null), new PedidoAoProvedor.Cliente("5542999540171", null),
				new PedidoAoProvedor.Contexto(false, "UTC"), List.of()).paraMapa();
		assertThat(mapa(m.get("atendente")).keySet()).containsExactly("numero_id");
		assertThat(mapa(m.get("cliente")).keySet()).containsExactly("telefone");
	}

	@Test
	void ca28_5_so_um_dos_opcionais_ausentes_mantem_a_ordem_dos_demais() {
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", null, "5500000000021"), new PedidoAoProvedor.Cliente("1", "x"),
				new PedidoAoProvedor.Contexto(false, "UTC"), List.of()).paraMapa();
		assertThat(List.copyOf(mapa(m.get("atendente")).keySet())).containsExactly("numero_id", "telefone");
	}

	@Test
	void ca28_5_mensagens_vazias_e_lista_vazia_nao_nula() {
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", null, null), new PedidoAoProvedor.Cliente("1", null),
				new PedidoAoProvedor.Contexto(false, "UTC"), List.of()).paraMapa();
		assertThat((List<?>) m.get("mensagens")).isEmpty();
	}

	@Test
	void ca28_5_autor_nulo_e_fuso_nulo_ficam_como_chave_com_valor_nulo() {
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", null, null), new PedidoAoProvedor.Cliente("1", null),
				new PedidoAoProvedor.Contexto(false, null),
				List.of(new PedidoAoProvedor.Mensagem("m-1", null, "texto", "", "2026-10-16T14:00:00-03:00"))).paraMapa();
		assertThat(mapa(m.get("contexto"))).containsKey("fuso").containsEntry("fuso", null);
		assertThat(mapa(((List<?>) m.get("mensagens")).getFirst())).containsKey("autor").containsEntry("autor", null);
	}

	@Test
	void ca28_5_unicode_e_ordem_das_mensagens_preservados() {
		var itens = new ArrayList<PedidoAoProvedor.Mensagem>();
		itens.add(new PedidoAoProvedor.Mensagem("m-1", "cliente", "texto", "ção 日本 😀 \"aspas\"\n", "2026-10-16T14:00:00-03:00"));
		itens.add(new PedidoAoProvedor.Mensagem("m-2", "ia", "texto", "", "2026-10-16T14:01:00-03:00"));
		var m = pedido(new PedidoAoProvedor.Atendente("n-1", "João – Vendas 😀", "5500000000021"),
				new PedidoAoProvedor.Cliente("1", "Zé 日本"), new PedidoAoProvedor.Contexto(true, "UTC"), itens).paraMapa();
		var lista = (List<?>) m.get("mensagens");
		assertThat(lista).hasSize(2);
		assertThat(mapa(lista.get(0)).get("texto")).isEqualTo("ção 日本 😀 \"aspas\"\n");
		assertThat(mapa(lista.get(1)).get("id")).isEqualTo("m-2");
		assertThat(mapa(m.get("atendente")).get("nome")).isEqualTo("João – Vendas 😀");
		assertThat(mapa(m.get("cliente")).get("nome_whatsapp")).isEqualTo("Zé 日本");
	}

	@Test
	void ca28_5_paraMapa_nao_altera_o_record_e_devolve_mapa_novo_a_cada_chamada() {
		var p = pedido(new PedidoAoProvedor.Atendente("n-1", null, null), new PedidoAoProvedor.Cliente("1", null),
				new PedidoAoProvedor.Contexto(false, "UTC"), List.of());
		var a = p.paraMapa();
		a.put("extra", 1);
		assertThat(p.paraMapa()).isNotSameAs(a).doesNotContainKey("extra").isEqualTo(p.paraMapa());
	}
}
