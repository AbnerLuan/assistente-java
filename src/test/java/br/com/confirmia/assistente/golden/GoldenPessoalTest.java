package br.com.confirmia.assistente.golden;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** CA22c.2, CA22c.4 e CA22c.6 no perfil PESSOAL (o padrão dos testes). */
class GoldenPessoalTest extends GoldenBase {

	@Override
	String perfil() {
		return "pessoal";
	}

	@Override
	Map<String, String> gets() {
		var m = RotasComuns.gets();
		m.put("/gateway/retorno", "/gateway/retorno");
		m.put("/gateway/retorno/", "/gateway/retorno/");
		return m;
	}

	@Override
	List<Erro> erros() {
		var l = new ArrayList<>(RotasComuns.erros());
		for (String metodo : List.of("DELETE", "PATCH", "POST", "PUT")) {
			l.add(new Erro(metodo + " /gateway/retorno", "404", metodo, "/gateway/retorno", null));
			l.add(new Erro(metodo + " /gateway/retorno/", "404", metodo, "/gateway/retorno/", null));
		}
		return l;
	}

	@Override
	Map<String, String> excluidas() {
		var m = new TreeMap<>(RotasComuns.excluidas());
		for (String metodo : List.of("HEAD", "OPTIONS", "TRACE")) {
			m.put(metodo + " /gateway/retorno", "x-compat: método sem corpo/uso pelo painel");
			m.put(metodo + " /gateway/retorno/", "x-compat: método sem corpo/uso pelo painel");
		}
		return m;
	}
}
