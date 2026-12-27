package main

/*
#include <stdlib.h>
*/
import "C"
import "unsafe"

//export PrismCommand
func PrismCommand(data *C.char, size C.int) *C.char {
	return C.CString(string(handle(C.GoBytes(unsafe.Pointer(data), size))))
}
